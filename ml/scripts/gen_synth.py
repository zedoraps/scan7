"""Stage 2: generate a synthetic YOLO dataset of Flip 7 cards on table backgrounds.

Each image is composed top-down (row / scattered / pile / large-card layouts from
config/synth.yaml; Skyjo's 3 x 4 grid layout from config/synth_skyjo.yaml), then rendered through a whole-scene phone-camera perspective (tilt 0-45°),
with per-card and whole-image photometric augmentation, banner-text randomization and
occluders. Labels are the axis-aligned bounds of each card's *visible* pixels in the final
image; cards hidden more than ~70% (occluded or outside the frame) get no label, and so (when the
config sets labels.min_card_w / max_blur_rel / noisy_sigma / key_region) do cards too small, blurred
or noisy to read and cards whose printed value is mostly covered: they stay as unlabelled clutter.

    uv run python scripts/gen_synth.py --count 200            # -> ml/out/synth
    uv run python scripts/gen_synth.py --count 5000 --seed 1 --workers 10

Output (Ultralytics layout): <out>/images/{train,val}/*.jpg, <out>/labels/{train,val}/*.txt,
<out>/dataset.yaml. The output dir is wiped first (only if it is empty or was made by this
script). Deterministic per --seed (independent of --workers).

Other card sets use their own synth config (`--config`), which can start from another one with
`base: synth.yaml` (top-level sections it sets replace the base's whole section) and choose the
cards config (`cards_config:`, class list), the cutout dirs (`cutouts:`, a list of
`{dir, classes?, text_inner?}`: `classes` takes only those classes from that dir, `text_inner` is
the banner word area of that dir's looks) and the default output dir (`out:`):

    uv run python scripts/gen_synth.py --config config/synth_vengeance.yaml --count 40 \
        --out out/synth_vengeance_sample                     # With a Vengeance
    uv run python scripts/gen_synth.py --config config/synth_skyjo.yaml --count 40 \
        --out out/synth_skyjo_sample                         # Skyjo (grid layout)
"""

from __future__ import annotations

import argparse
import multiprocessing as mp
import shutil
import time
from collections import Counter
from pathlib import Path

import cv2
import numpy as np
import yaml
from PIL import Image, ImageDraw, ImageFont

ML = Path(__file__).resolve().parents[1]
CARDS_CONFIG = ML / "config" / "cards.yaml"
SYNTH_CONFIG = ML / "config" / "synth.yaml"
CUTOUTS = ML / "out" / "cutouts"
BACKGROUNDS = ML / "data" / "backgrounds"
OBJECTS = ML / "data" / "objects"  # RGBA cut-outs of table clutter (train photos only)
CACHE = ML / "out" / "cache"
DEFAULT_OUT = ML / "out" / "synth"
MARKER = ".gen_synth"  # marks an output dir as ours (safe to wipe)

SKIN_TONES = [  # BGR
    (172, 196, 241), (150, 180, 230), (128, 160, 214), (110, 140, 196), (90, 118, 170),
    (70, 95, 140), (55, 72, 110), (160, 185, 225), (140, 170, 222),
]
PEN_COLORS = [(40, 30, 25), (120, 50, 20), (30, 30, 170), (230, 230, 230), (40, 120, 40), (20, 160, 220),
              (90, 90, 90), (160, 60, 120)]
TEXT_FILLS = [(70, 185, 225), (60, 170, 215), (90, 200, 235), (60, 150, 200), (75, 95, 120), (60, 70, 95),
              (55, 60, 75)]  # BGR: ochre/yellow like the print, sometimes brown/dark ink
TEXT_STROKES = [(70, 40, 45), (60, 45, 60), (45, 45, 60), (40, 50, 70)]


def load_yaml(p: Path) -> dict:
    with open(p) as f:
        return yaml.safe_load(f)


def load_synth_config(p: Path) -> dict:
    """A synth config; `base: <file>` (relative to this file) is loaded first and every top-level
    section this file sets replaces the base's section as a whole (no deep merge)."""
    p = Path(p)
    cfg = load_yaml(p) or {}
    base = cfg.pop("base", None)
    if base:
        merged = load_synth_config(p.parent / base)
        merged.update(cfg)
        return merged
    return cfg


def cards_config_path(cfg: dict) -> Path:
    """The cards config (class list) a synth config uses, default config/cards.yaml."""
    return ML / cfg["cards_config"] if cfg.get("cards_config") else CARDS_CONFIG


def cutout_dirs(cfg: dict | None = None) -> list[dict]:
    """synth config `cutouts:` as [{dir: Path, classes: set | None, text_inner: list | None}];
    default: out/cutouts with all classes. Entries may be plain dir strings (relative to ml/)."""
    spec = (cfg or {}).get("cutouts") or [str(CUTOUTS.relative_to(ML))]
    out = []
    for e in spec:
        e = {"dir": e} if isinstance(e, str) else dict(e)
        only = e.get("classes")
        out.append({"dir": ML / e["dir"], "classes": None if only is None else [str(c) for c in only],
                    "text_inner": e.get("text_inner")})
    return out


def class_of(stem: str, classes: list[str]) -> str:
    """'12_2' -> '12', 'second_chance' -> 'second_chance'."""
    if stem in classes:
        return stem
    base, _, suffix = stem.rpartition("_")
    if base in classes and suffix.isdigit():
        return base
    raise ValueError(f"{stem}: not a known class name (see config/cards.yaml)")


# ---------------------------------------------------------------- random helpers


def U(rng, r) -> float:
    return float(rng.uniform(r[0], r[1]))


def RI(rng, r) -> int:
    return int(rng.integers(r[0], r[1] + 1))


def pick(rng, weights: dict):
    keys = list(weights)
    p = np.array([weights[k] for k in keys], np.float64)
    return keys[int(rng.choice(len(keys), p=p / p.sum()))]


# ---------------------------------------------------------------- matrices


def T(x, y):
    return np.array([[1, 0, x], [0, 1, y], [0, 0, 1]], np.float64)


def S(sx, sy=None):
    return np.diag([sx, sx if sy is None else sy, 1.0])


def R(deg):
    a = np.deg2rad(deg)
    c, s = np.cos(a), np.sin(a)
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]], np.float64)


def apply_h(h, pts):
    pts = np.asarray(pts, np.float64)
    p = np.c_[pts, np.ones(len(pts))] @ h.T
    return p[:, :2] / p[:, 2:3]


def soft_blur(m, sigma):
    """Gaussian blur of a smooth mask; large sigmas run on a downscaled copy (fast)."""
    sigma = float(sigma)
    if sigma <= 6:
        return cv2.GaussianBlur(m, (0, 0), max(0.3, sigma))
    f = 3.0 / sigma
    h, w = m.shape[:2]
    small = cv2.resize(m, (max(1, int(w * f)), max(1, int(h * f))), interpolation=cv2.INTER_AREA)
    small = cv2.GaussianBlur(small, (0, 0), 3.0)
    return cv2.resize(small, (w, h), interpolation=cv2.INTER_LINEAR)


def poly_area(q):
    x, y = q[:, 0], q[:, 1]
    return 0.5 * abs(np.dot(x, np.roll(y, -1)) - np.dot(y, np.roll(x, -1)))


def camera_homography(rng, cfg, w, h):
    """Scene (top-down, w x h px) -> image of a phone orbiting the scene centre at a tilt."""
    c = cfg["camera"]
    fov = U(rng, c["fov_long"])
    f = 0.5 * max(w, h) / np.tan(np.deg2rad(fov) / 2)
    lo, hi = c["tilt"]
    tilt = lo + (hi - lo) * rng.random() ** c.get("tilt_power", 1.0)
    steep = bool(c.get("p_steep")) and rng.random() < c["p_steep"]
    if steep:
        tilt = U(rng, c["steep_tilt"])  # a steep look across the table
    phi = rng.uniform(0, 2 * np.pi)

    def cam(tilt_deg):
        q, _ = cv2.Rodrigues(np.array([np.cos(phi), np.sin(phi), 0.0]) * np.deg2rad(tilt_deg))
        qt = q.T
        # camera at distance f from the plane centre (unit scale at the centre), looking at it
        hc = np.diag([f, f, 1.0]) @ np.c_[qt[:, 0], qt[:, 1], [0, 0, f]]
        return hc / hc[2, 2]

    hcam = cam(tilt)
    if steep:
        # Flatten until no image corner (with some room for shift) shrinks below min_far_scale of
        # the centre's scale: keeps the horizon (and the background's edge) out of the frame. (The
        # plain tilt range can reach further at a corner; a steep view only goes as far as this.)
        corners = np.array([[-1, -1], [1, -1], [1, 1], [-1, 1]], np.float64) * [w * 0.55, h * 0.55]
        while tilt > lo:
            wz = np.c_[corners, np.ones(4)] @ np.linalg.inv(hcam)[2]
            if wz.min() > 0 and (wz.min() / np.linalg.inv(hcam)[2, 2]) ** 1.5 >= c.get("min_far_scale", 0.3):
                break
            tilt -= 1.0
            hcam = cam(tilt)
    post = T(w / 2 + U(rng, [-1, 1]) * c["shift"] * w, h / 2 + U(rng, [-1, 1]) * c["shift"] * h)
    post = post @ R(U(rng, [-c["roll"], c["roll"]])) @ S(U(rng, c["scale"]))
    return post @ hcam @ T(-w / 2, -h / 2)


def local_scale(hs, w, h):
    """Image-per-scene linear scale of every pixel relative to the image centre (h x w float32):
    < 1 where the table is farther away than at the centre."""
    hi = np.linalg.inv(hs)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    wz = hi[2, 0] * xx + hi[2, 1] * yy + hi[2, 2]
    wc = hi[2, 0] * w / 2 + hi[2, 1] * h / 2 + hi[2, 2]
    return (np.clip(wz / wc, 1e-3, None) ** 1.5).astype(np.float32)


# ---------------------------------------------------------------- assets


def bg_cache_dir(cfg) -> Path:
    return CACHE / f"backgrounds_{int(cfg['background']['cache_long_side'])}"


def _cache_one(args):
    src, dst, n = args
    img = cv2.imread(str(src), cv2.IMREAD_COLOR)
    if img is None:
        raise RuntimeError(f"cannot read {src}")
    s = n / max(img.shape[:2])
    if s < 1:
        img = cv2.resize(img, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    cv2.imwrite(str(dst), img, [cv2.IMWRITE_JPEG_QUALITY, 95])
    return dst


def prepare_backgrounds(cfg, workers) -> list[Path]:
    """Pre-resize background photos once (cached by name + mtime)."""
    n = int(cfg["background"]["cache_long_side"])
    d = bg_cache_dir(cfg)
    d.mkdir(parents=True, exist_ok=True)
    jobs, out = [], []
    for f in sorted(BACKGROUNDS.glob("*.jpg")):
        dst = d / f.name
        if not dst.exists() or dst.stat().st_mtime < f.stat().st_mtime:
            jobs.append((f, dst, n))
        out.append(dst)
    if jobs:
        print(f"caching {len(jobs)} backgrounds at {n}px ...")
        with mp.Pool(workers) as pool:
            pool.map(_cache_one, jobs)
    if not out:
        raise RuntimeError(f"no backgrounds in {BACKGROUNDS}")
    return out


def cutout_files(classes, cfg: dict | None = None) -> dict[str, list[Path]]:
    """Cutout PNGs per class from all cutout dirs (in config order, then by name). A dir without
    a `classes` filter must only hold classes of `classes`; with a filter, other stems are skipped."""
    files: dict[str, list[Path]] = {c: [] for c in classes}
    for d in cutout_dirs(cfg):
        only = d["classes"]
        if only is not None and set(only) - set(classes):
            raise ValueError(f"cutouts {d['dir']}: classes {sorted(set(only) - set(classes))} are not in the class list")
        if not d["dir"].is_dir():
            raise RuntimeError(f"no cutout dir {d['dir']} (run make_cutouts.py)")
        for f in sorted(d["dir"].glob("*.png")):
            if only is None:
                files[class_of(f.stem, classes)].append(f)
                continue
            try:
                files[class_of(f.stem, only)].append(f)
            except ValueError:
                pass  # a class this dir does not contribute
    return files


def load_cutouts(classes, cfg: dict | None = None) -> dict[str, list[np.ndarray]]:
    cut: dict[str, list[np.ndarray]] = {c: [] for c in classes}
    for c, fs in cutout_files(classes, cfg).items():
        for f in fs:
            img = cv2.imread(str(f), cv2.IMREAD_UNCHANGED)
            if img is None or img.ndim != 3 or img.shape[2] != 4:
                raise RuntimeError(f"{f}: not an RGBA image")
            cut[c].append(img)
    missing = [c for c, v in cut.items() if not v]
    if missing:
        dirs = ", ".join(str(d["dir"]) for d in cutout_dirs(cfg))
        raise RuntimeError(f"missing cutouts for {missing} in {dirs} (run make_cutouts.py)")
    return cut


def variant_table(classes, cfg) -> tuple[dict[str, np.ndarray], dict[str, list]]:
    """Per class: pick probabilities of its cutouts (same order as load_cutouts) and the banner
    inner box per cutout (None = text.inner). synth.yaml `variants` is keyed by source stem
    (<cutout dir>/sources.yaml, written by make_cutouts.py) or, where stems of two dirs collide, by
    the source path (e.g. data/cards_flat/01.jpg): a listed look gets its share of the class's
    instances, the remaining share is split evenly among the class's other looks. A look without
    its own variants.text_inner gets its cutout dir's `text_inner` (if set)."""
    vc = cfg.get("variants") or {}
    weights = {str(k): float(v) for k, v in (vc.get("weights") or {}).items()}
    inners = {str(k): v for k, v in (vc.get("text_inner") or {}).items()}
    dirs = cutout_dirs(cfg)
    sources, dir_inner = {}, {}  # cutout path -> source path (relative to ml/) / its dir's text_inner
    for d in dirs:
        src_file = d["dir"] / "sources.yaml"
        srcs = (yaml.safe_load(src_file.read_text()) or {}) if src_file.exists() else {}
        for f in d["dir"].glob("*.png"):
            sources[f] = str(srcs.get(f.stem, f.stem))
            dir_inner[f] = d["text_inner"]

    def key(f: Path, table: dict) -> str | None:
        src = sources.get(f, f.stem)
        return src if src in table else Path(src).stem if Path(src).stem in table else None

    used = set()
    probs, inner = {}, {}
    for c, fs in cutout_files(classes, cfg).items():
        wk = [key(f, weights) for f in fs]
        fixed = [weights[k] if k else None for k in wk]
        used.update(k for k in wk if k)
        given = sum(w for w in fixed if w is not None)
        n_free = sum(w is None for w in fixed)
        if given > 1 + 1e-9 or (n_free == 0 and abs(given - 1) > 1e-9 and fs):
            raise ValueError(f"variants.weights for class {c} sum to {given}")
        rest = (1 - given) / n_free if n_free else 0.0
        p = np.array([rest if w is None else w for w in fixed], np.float64)
        probs[c] = p / p.sum() if len(p) else p
        ik = [key(f, inners) for f in fs]
        inner[c] = [inners[k] if k else dir_inner.get(f) for f, k in zip(fs, ik)]
        used.update(k for k in ik if k)
    unknown = (set(weights) | set(inners)) - used
    if unknown:
        where = ", ".join(str(d["dir"] / "sources.yaml") for d in dirs)
        raise ValueError(f"synth config variants refer to unknown cutout sources {sorted(unknown)} "
                         f"(see {where}; run make_cutouts.py)")
    return probs, inner


# ---------------------------------------------------------------- worker state

G: dict = {}


def init_worker(cfg, cards_cfg, bg_paths):
    cv2.setNumThreads(1)
    G["cfg"] = cfg
    G["classes"] = cards_cfg["classes"]
    G["number"] = set(cards_cfg["number_classes"])
    G["cutouts"] = load_cutouts(cards_cfg["classes"], cfg)
    G["variant_p"], G["variant_inner"] = variant_table(cards_cfg["classes"], cfg)
    G["class_p"] = class_probs(cards_cfg["classes"], cfg)
    G["bgs"] = bg_paths
    G["fonts"] = [p for p in cfg["text"]["fonts"] if Path(p).exists()]
    G["font_cache"] = {}


def font(path, size):
    key = (path, size)
    if key not in G["font_cache"]:
        G["font_cache"][key] = ImageFont.truetype(path, size)
    return G["font_cache"][key]


# ---------------------------------------------------------------- text randomization


def fake_word(rng, cfg) -> str:
    forbidden = set(cfg["text"]["forbidden"])
    while True:
        n = RI(rng, cfg["text"]["word_len"])
        # mix vowels in so the words look word-like
        vowels, cons = "AEIOU", "BCDFGHJKLMNPRSTVWXZ"
        w = "".join(rng.choice(list(vowels if (i % 2 == 1) ^ (rng.random() < 0.25) else cons)) for i in range(n))
        if w not in forbidden:
            return w


def render_word(rng, roi, word):
    """Draw `word` centred into the BGR roi (in place)."""
    h, w = roi.shape[:2]
    fill = tuple(int(np.clip(c + rng.normal(0, 12), 0, 255)) for c in TEXT_FILLS[rng.integers(len(TEXT_FILLS))])
    stroke = TEXT_STROKES[rng.integers(len(TEXT_STROKES))]
    target_h = int(h * rng.uniform(0.5, 0.75))
    spacing = rng.uniform(0.05, 0.3)
    if G["fonts"]:
        path = G["fonts"][rng.integers(len(G["fonts"]))]
        size = max(8, int(target_h * 1.3))
        for _ in range(12):
            f = font(path, size)
            widths = [f.getbbox(ch)[2] - f.getbbox(ch)[0] for ch in word]
            gap = spacing * size * 0.5
            total = sum(widths) + gap * (len(word) - 1)
            bb = f.getbbox(word)
            if total <= 0.9 * w and bb[3] - bb[1] <= 0.85 * h:
                break
            size = int(size * 0.88)
        pil = Image.fromarray(cv2.cvtColor(roi, cv2.COLOR_BGR2RGB))
        d = ImageDraw.Draw(pil)
        sw = max(1, int(round(size * rng.uniform(0.04, 0.09))))
        x = (w - total) / 2
        top = f.getbbox(word)[1]
        y = (h - (f.getbbox(word)[3] - top)) / 2 - top
        shadow = rng.random() < 0.5
        rgb_fill, rgb_stroke = fill[::-1], stroke[::-1]
        for ch, cw in zip(word, widths):
            x0 = x - f.getbbox(ch)[0]
            if shadow:
                d.text((x0 + sw, y + sw), ch, font=f, fill=rgb_stroke)
            d.text((x0, y), ch, font=f, fill=rgb_fill, stroke_width=sw, stroke_fill=rgb_stroke)
            x += cw + gap
        roi[:] = cv2.cvtColor(np.asarray(pil), cv2.COLOR_RGB2BGR)
    else:  # Hershey fallback
        face = cv2.FONT_HERSHEY_DUPLEX
        scale = cv2.getFontScaleFromHeight(face, target_h, 3)
        (tw, th), _ = cv2.getTextSize(word, face, scale, 3)
        if tw > 0.9 * w:
            scale *= 0.9 * w / tw
            (tw, th), _ = cv2.getTextSize(word, face, scale, 3)
        org = (int((w - tw) / 2), int((h + th) / 2))
        cv2.putText(roi, word, org, face, scale, stroke, 5, cv2.LINE_AA)
        cv2.putText(roi, word, org, face, scale, fill, 2, cv2.LINE_AA)


def randomize_text(rng, rgba, cfg, inner=None):
    """Replace / blur / erase the word inside the banner of a number card (copy returned).
    `inner`: banner inner box of this look (fractions of w/h), default text.inner."""
    t = cfg["text"]
    h, w = rgba.shape[:2]
    x0, y0, x1, y1 = (int(round(v * s)) for v, s in zip(inner or t["inner"], (w, h, w, h)))
    out = rgba.copy()
    roi = np.ascontiguousarray(out[y0:y1, x0:x1, :3])
    mode = pick(rng, t["modes"])
    if mode == "blur":
        roi = cv2.GaussianBlur(roi, (0, 0), U(rng, t["blur_sigma"]))
    else:
        # erase the printed word: inpaint everything that is not banner cream
        lab = cv2.cvtColor(roi, cv2.COLOR_BGR2LAB).astype(np.float32)
        cream = np.median(lab.reshape(-1, 3), axis=0)
        dist = np.linalg.norm(lab - cream, axis=2)
        m = (dist > 18).astype(np.uint8) * 255
        m = cv2.dilate(m, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7)))
        roi = cv2.inpaint(roi, m, 5, cv2.INPAINT_TELEA)
        if mode == "word":
            render_word(rng, roi, fake_word(rng, cfg))
            roi = cv2.GaussianBlur(roi, (0, 0), rng.uniform(0.5, 1.2))
    out[y0:y1, x0:x1, :3] = roi
    return out


# ---------------------------------------------------------------- layouts
# A card placement is (cls, cx, cy, width_px, angle_deg) in top-down scene coordinates;
# lists are in z order (bottom first).


def class_probs(classes, cfg) -> np.ndarray:
    """Pick probability per class: synth.yaml class_weights (relative, default 1.0 each)."""
    cw = {str(k): float(v) for k, v in (cfg.get("class_weights") or {}).items()}
    unknown = set(cw) - set(classes)
    if unknown:
        raise ValueError(f"class_weights: unknown classes {sorted(unknown)}")
    p = np.array([cw.get(c, 1.0) for c in classes], np.float64)
    return p / p.sum()


def sample_class(rng):
    p = G["class_p"]
    if p.max() - p.min() < 1e-12:  # uniform: same random stream as before class_weights existed
        return G["classes"][rng.integers(len(G["classes"]))]
    return G["classes"][int(rng.choice(len(G["classes"]), p=p))]


def make_deck(rng, d, aspect, w, h, card_w, avoid=None):
    """A small stack of face-down cards (draw / discard pile) somewhere in the image: backs with a
    small messy offset, so mostly only the top card and slivers of the others show."""
    n = RI(rng, d["n_cards"])
    cw = card_w * U(rng, d["scale"])
    ch = cw / aspect
    for _ in range(30):
        center = np.array([rng.uniform(0.05, 0.95) * w, rng.uniform(0.05, 0.95) * h])
        if avoid is None or np.linalg.norm(center - avoid) > 1.2 * ch:
            break
    base = rng.uniform(0, 360)
    cards = []
    for _ in range(n):
        p = center + rng.normal(0, U(rng, d["offset"]), 2) * cw
        cards.append(["back", p[0], p[1], cw, base + rng.uniform(-d["rot"], d["rot"])])
    return cards


def make_row(rng, c, aspect, w, h, center, theta, n, card_w=None, span=None):
    d = np.array([np.cos(np.deg2rad(theta)), np.sin(np.deg2rad(theta))])
    nrm = np.array([-d[1], d[0]])
    if rng.random() < c["p_overlap"]:
        s = -U(rng, c["overlap"])
    else:
        s = U(rng, c["gap"])
    if card_w is None:
        ext = min(w / max(abs(d[0]), 1e-6), h / max(abs(d[1]), 1e-6))
        length = span * ext
        card_w = length / (n + (n - 1) * s)
        card_w = min(card_w, c["max_card_long"] * min(w, h) * aspect)
        card_w = max(card_w, c["min_card_w"])
    steps = [0.0]
    for _ in range(n - 1):
        steps.append(steps[-1] + card_w * (1 + s + rng.uniform(-1, 1) * c["spacing_jitter"]))
    steps = np.array(steps) - steps[-1] / 2
    cards = []
    for t in steps:
        off = rng.uniform(-1, 1, 2) * c["offset_jitter"] * card_w
        p = center + d * (t + off[0]) + nrm * off[1]
        ang = theta + rng.uniform(-c["rot_jitter"], c["rot_jitter"])
        if rng.random() < c["p_card_flip180"]:
            ang += 180
        cards.append([sample_class(rng), p[0], p[1], card_w, ang])
    put_pair(rng, (G.get("cfg") or {}).get("pairs"), cards)
    if rng.random() < 0.5:
        cards.reverse()  # which neighbour lies on top when overlapping
    return cards, card_w


def put_pair(rng, pc, cards):
    """synth config `pairs`: with probability p, two neighbouring cards of a row become one of the
    confusable pairs in `sets` (e.g. 8 next to 5), in random order."""
    if not pc or len(cards) < 2 or rng.random() >= pc["p"]:
        return
    sets = pc["sets"]
    pair = [str(v) for v in sets[int(rng.integers(len(sets)))]]
    if rng.random() < 0.5:
        pair.reverse()
    i = int(rng.integers(len(cards) - 1))
    cards[i][0], cards[i + 1][0] = pair


def check_pairs(classes, cfg):
    """pairs.sets must name known classes, two per set."""
    pc = cfg.get("pairs")
    for st in (pc or {}).get("sets", []):
        st = [str(v) for v in st]
        if len(st) != 2 or set(st) - set(classes):
            raise ValueError(f"pairs: {st} is not a pair of known classes")


def layout_row(rng, cfg, aspect, w, h):
    c = cfg["row"]
    n = RI(rng, c["n_cards"])
    theta = rng.uniform(0, 360)
    center = np.array([w / 2, h / 2]) + rng.uniform(-1, 1, 2) * c["center_jitter"] * np.array([w, h])
    cards, cw = make_row(rng, c, aspect, w, h, center, theta, n, span=U(rng, c["span"]))
    if rng.random() < c["p_neighbour"]:
        ch = cw / aspect
        nrm = np.array([-np.sin(np.deg2rad(theta)), np.cos(np.deg2rad(theta))])
        side = 1 if rng.random() < 0.5 else -1
        nrm = nrm * side
        cw2 = cw * U(rng, c["neighbour_scale"])
        ch2 = cw2 / aspect
        edge = abs(w / 2 * nrm[0]) + abs(h / 2 * nrm[1])
        dist = edge + U(rng, c["neighbour_edge_offset"]) * ch2
        rel = np.dot(np.array([w / 2, h / 2]) + nrm * dist - center, nrm)
        dist += max(0.0, 1.1 * (ch + ch2) / 2 - rel)
        d = np.array([nrm[1], -nrm[0]])
        nc = np.array([w / 2, h / 2]) + nrm * dist + d * rng.uniform(-0.3, 0.3) * min(w, h)
        th2 = theta + rng.uniform(-c["neighbour_angle"], c["neighbour_angle"]) + (180 if rng.random() < 0.5 else 0)
        nb, _ = make_row(rng, c, aspect, w, h, nc, th2, RI(rng, c["neighbour_n"]), card_w=cw2)
        cards = nb + cards
    d = cfg.get("deck")
    if d and rng.random() < d["p_row"]:
        cards = make_deck(rng, d, aspect, w, h, cw, avoid=center) + cards
    return cards


def layout_scattered(rng, cfg, aspect, w, h):
    c = cfg["scattered"]
    n = RI(rng, c["n_cards"])
    cw = U(rng, c["card_w"]) * min(w, h)
    m = c["margin"]
    cards, centers = [], []
    for _ in range(n):
        for _ in range(60):
            p = np.array([rng.uniform(-m, 1 + m) * w, rng.uniform(-m, 1 + m) * h])
            if all(np.linalg.norm(p - q) >= (1 - c["max_overlap"]) * 1.2 * cw / aspect for q in centers):
                centers.append(p)
                cards.append([sample_class(rng), p[0], p[1], cw * rng.uniform(0.9, 1.1), rng.uniform(0, 360)])
                break
    return cards


def layout_pile(rng, cfg, aspect, w, h):
    c = cfg["pile"]
    cards = []
    for _ in range(RI(rng, c["n_piles"])):
        if rng.random() < c.get("p_back_pile", 0.0):  # a face-down deck instead of a face-up pile
            cards += make_deck(rng, cfg["deck"], aspect, w, h, U(rng, c["card_w"]) * min(w, h))
            continue
        n = RI(rng, c["n_cards"])
        cw = U(rng, c["card_w"]) * min(w, h)
        ch = cw / aspect
        center = np.array([rng.uniform(0.2, 0.8) * w, rng.uniform(0.2, 0.8) * h])
        base = rng.uniform(0, 360)
        if rng.random() < c["p_fan"]:
            step = U(rng, c["fan_step"])
            for i in range(n):
                ang = base + (i - (n - 1) / 2) * step
                p = center + apply_h(R(ang), [[0, -0.35 * ch]])[0]
                cards.append([sample_class(rng), p[0], p[1], cw, ang])
        else:
            for _ in range(n):
                p = center + rng.normal(0, c["pile_offset"], 2) * cw
                cards.append([sample_class(rng), p[0], p[1], cw, base + rng.uniform(-40, 40)])
    return cards


def layout_large(rng, cfg, aspect, w, h):
    c = cfg["large"]
    n = RI(rng, c["n_cards"])
    ch = U(rng, c["card_h"]) * min(w, h)
    cw = ch * aspect
    theta = rng.uniform(0, 360)
    d = np.array([np.cos(np.deg2rad(theta)), np.sin(np.deg2rad(theta))])
    center = np.array([w / 2, h / 2]) + rng.uniform(-1, 1, 2) * c["center_jitter"] * np.array([w, h])
    step = cw * (1 + U(rng, c["gap"]))
    cards = []
    for i in range(n):
        p = center + d * (i - (n - 1) / 2) * step
        cards.append([sample_class(rng), p[0], p[1], cw, theta + rng.uniform(-c["rot"], c["rot"])])
    return cards


def make_grid(rng, c, aspect, center, theta, card_w):
    """A Skyjo grid: rows x columns of cards around `center`, turned by `theta`. Whole columns may
    be cleared (their gap closed up or left open), single cards may be missing or face down."""
    ch = card_w / aspect
    n_rows, n_cols = RI(rng, c["n_rows"]), RI(rng, c["n_cols"])
    cols = [j for j in range(n_cols) if rng.random() >= c["p_cleared"]] or [int(rng.integers(n_cols))]
    if rng.random() < c["p_close_gap"]:
        cols = list(range(len(cols)))  # the remaining columns pushed together
    gx, gy = U(rng, c["gap"]), U(rng, c["gap"])
    rot = R(theta)
    cards = []
    for i in range(n_rows):
        for j in cols:
            if rng.random() < c["p_missing"]:
                continue
            local = np.array([(j - (n_cols - 1) / 2) * card_w * (1 + gx), (i - (n_rows - 1) / 2) * ch * (1 + gy)])
            local += rng.uniform(-1, 1, 2) * c["offset_jitter"] * card_w
            p = center + apply_h(rot, [local])[0]
            ang = theta + rng.uniform(-c["rot_jitter"], c["rot_jitter"]) + (180 if rng.random() < 0.5 else 0)
            cls = "back" if rng.random() < c["p_back"] else sample_class(rng)
            cards.append([cls, p[0], p[1], card_w, ang])
    rng.shuffle(cards)  # which neighbour lies on top where they touch
    return cards


def layout_grid(rng, cfg, aspect, w, h):
    """Skyjo: one player's grid (3 x 4, some columns cleared) roughly centred, sometimes a
    neighbour's grid partly in view at an edge, a face-down deck and a face-up discard pile."""
    c = cfg["grid"]
    card_w = U(rng, c["card_w"]) * min(w, h)
    theta = rng.uniform(0, 360)
    center = np.array([w / 2, h / 2]) + rng.uniform(-1, 1, 2) * c["center_jitter"] * np.array([w, h])
    cards = make_grid(rng, c, aspect, center, theta, card_w)
    if rng.random() < c["p_neighbour"]:
        # Beside the grid (left / right / above / below it), far enough that the two don't overlap.
        side = rng.integers(4)
        span = np.array([4 * card_w, 3 * card_w / aspect]) * 1.1
        local = np.array([[1, 0], [-1, 0], [0, 1], [0, -1]][side], np.float64)
        dist = float(np.dot(np.abs(local), span)) + U(rng, c["neighbour_gap"]) * card_w
        nc = center + apply_h(R(theta), [local * dist])[0]
        th2 = theta + rng.uniform(-c["neighbour_angle"], c["neighbour_angle"])
        cards = make_grid(rng, c, aspect, nc, th2, card_w * U(rng, c["neighbour_scale"])) + cards
    if rng.random() < c["p_piles"]:
        d = cfg["deck"]
        cards = make_deck(rng, d, aspect, w, h, card_w, avoid=center) + cards
        p = np.array([rng.uniform(0.05, 0.95) * w, rng.uniform(0.05, 0.95) * h])
        cards = [[sample_class(rng), p[0], p[1], card_w * U(rng, d["scale"]), rng.uniform(0, 360)]] + cards
    return cards


def far_row(rng, cfg, aspect, w, h, hs, card_w):
    """far_row: another player's row near the far image edge (the edge where the table is farthest
    away, so its cards come out small under a steep camera), often cut by the frame. Same physical
    card size as the layout's cards (times far_row.scale); placed in scene coordinates."""
    fr = cfg["far_row"]
    mids = np.array([[w / 2, 0], [w, h / 2], [w / 2, h], [0, h / 2]], np.float64)
    hi = np.linalg.inv(hs)
    wz = np.c_[mids, np.ones(4)] @ hi[2]
    e = int(np.argmin(wz)) if rng.random() < fr["p_far_edge"] else int(rng.integers(4))
    along, inset = rng.uniform(0.15, 0.85), U(rng, fr["inset"])
    pt = [(along * w, inset * h), (w - inset * w, along * h), (along * w, h - inset * h), (inset * w, along * h)][e]
    if np.r_[pt, 1.0] @ hi[2] <= 1e-6:
        return []
    center = apply_h(hi, [pt])[0]
    theta = rng.uniform(0, 360)
    cards, _ = make_row(rng, cfg["row"], aspect, w, h, center, theta, RI(rng, fr["n_cards"]),
                        card_w=card_w * U(rng, fr["scale"]))
    return cards


def draw_distractor(rng, dc, img, targets, ref_w):
    """distractors: one glass (clear or beer), phone or tea light drawn into img (float32, in
    place), seen from above with some perspective squash. Returns the bool mask of what hides the
    table (a clear glass only by its rim)."""
    h, w = img.shape[:2]
    s = min(h, w)
    kind = pick(rng, dc["weights"])
    if len(targets) and rng.random() < dc["p_near_card"]:
        c = np.asarray(targets[int(rng.integers(len(targets)))], np.float64) + rng.normal(0, 0.9, 2) * ref_w
    else:
        c = np.array([rng.uniform(0, w), rng.uniform(0, h)])
    ci = (int(c[0]), int(c[1]))
    squash, ang = rng.uniform(0.55, 1.0), rng.uniform(0, 180)

    def ell(r, f=1.0, thick=-1):
        m = np.zeros((h, w), np.float32)
        cv2.ellipse(m, ci, (max(1, int(r * f)), max(1, int(r * f * squash))), ang, 0, 360, 1.0, thick, cv2.LINE_AA)
        return m

    def blend(m, tex, a=1.0):
        img[:] = img + (tex - img) * (m * a)[..., None]

    if kind == "glass":
        r = U(rng, dc["glass_r"]) * s
        inner = soft_blur(ell(r, 0.97), max(0.5, r * 0.02))
        mag = rng.uniform(1.04, 1.15)  # the base and liquid magnify the table a little
        refr = cv2.warpAffine(img, cv2.getRotationMatrix2D((float(c[0]), float(c[1])), 0, mag), (w, h),
                              borderMode=cv2.BORDER_REFLECT_101)
        beer = rng.random() < dc["p_beer"]
        if beer:
            tint = np.array([0.45, 0.85, 1.05], np.float32) * rng.uniform(0.85, 1.1)
            a = rng.uniform(0.25, 0.6)
            refr = refr * (1 - a) + (refr * tint + np.array([0, 20, 40], np.float32)) * a
        else:
            refr = refr * rng.uniform(1.0, 1.08)
        blend(inner, refr)
        rim_w = max(2, int(r * rng.uniform(0.04, 0.1)))
        rim = soft_blur(ell(r, 1.0, rim_w), max(0.5, rim_w * 0.4))
        blend(rim, np.full(3, 235, np.float32), rng.uniform(0.35, 0.7))
        dark = soft_blur(ell(r, 0.9, max(1, rim_w // 2)), max(0.5, rim_w * 0.3))
        img *= (1 - 0.25 * dark)[..., None]
        hl = np.zeros((h, w), np.float32)  # a curved highlight on the rim
        a0 = rng.uniform(0, 360)
        cv2.ellipse(hl, ci, (max(1, int(r * 0.93)), max(1, int(r * 0.93 * squash))), ang, a0, a0 + rng.uniform(30, 90),
                    1.0, max(1, rim_w), cv2.LINE_AA)
        blend(soft_blur(hl, max(0.5, rim_w * 0.5)), np.full(3, 252, np.float32), 0.8)
        return (inner >= 0.5) if beer and a >= 0.5 else (rim >= 0.5)
    if kind == "phone":
        L = U(rng, dc["phone_len"]) * s
        W = L * rng.uniform(0.45, 0.5)
        squash = max(squash, 0.8)
        box = cv2.boxPoints(((float(c[0]), float(c[1])), (W, L * squash), ang)).astype(np.float32)
        m = np.zeros((h, w), np.float32)
        cv2.fillPoly(m, [box.astype(np.int32)], 1.0, cv2.LINE_AA)
        m = np.clip(soft_blur(m, W * 0.06) * 2 - 0.5, 0, 1)  # rounded corners
        sh = np.roll(soft_blur(m, W * 0.12), (int(W * 0.06), int(W * 0.06)), axis=(0, 1))
        img *= (1 - 0.4 * sh)[..., None]
        tex = np.empty((h, w, 3), np.float32)
        tex[:] = np.array([rng.uniform(15, 45)] * 3, np.float32) * (1 + rng.uniform(-0.1, 0.1, 3)).astype(np.float32)
        if rng.random() < dc["p_screen"]:  # lit screen with some coloured blocks
            scr = np.zeros((h, w), np.float32)
            sb = cv2.boxPoints(((float(c[0]), float(c[1])), (W * 0.88, L * squash * 0.9), ang)).astype(np.int32)
            cv2.fillPoly(scr, [sb], 1.0)
            base = np.array(rng.uniform(60, 200, 3), np.float32)
            tex = tex + (base - tex) * scr[..., None]
            for _ in range(int(rng.integers(2, 7))):
                q = box.mean(axis=0) + rng.uniform(-0.3, 0.3, 2) * [W, L * squash]
                bl = np.zeros((h, w), np.float32)
                bb = cv2.boxPoints(((float(q[0]), float(q[1])), (W * rng.uniform(0.2, 0.7), L * squash * rng.uniform(0.05, 0.2)),
                                    ang)).astype(np.int32)
                cv2.fillPoly(bl, [bb], 1.0)
                tex = tex + (np.array(rng.uniform(0, 255, 3), np.float32) - tex) * (bl * scr)[..., None]
        refl = capsule_mask((h, w), box[0], box[2], W * 0.25).astype(np.float32) / 255  # glass reflection
        tex = tex + (255 - tex) * (soft_blur(refl, W * 0.1) * rng.uniform(0.05, 0.2))[..., None]
        blend(m, tex)
        return m >= 0.5
    if kind == "object":
        # a real object cut from our own train photos (data/objects/*.png, RGBA): coaster, lighter, cigarette pack
        files = sorted(OBJECTS.glob("*.png"))
        tex4 = cv2.imread(str(files[int(rng.integers(len(files)))]), cv2.IMREAD_UNCHANGED).astype(np.float32)
        th, tw = tex4.shape[:2]
        k = U(rng, dc["object_size"]) * s / max(th, tw)
        M = cv2.getRotationMatrix2D((tw / 2, th / 2), ang * 2, k)
        M[1] *= max(squash, 0.6)
        M[:, 2] += c - M @ np.array([tw / 2, th / 2, 1.0])
        wr = cv2.warpAffine(tex4, M, (w, h), flags=cv2.INTER_AREA if k < 1 else cv2.INTER_LINEAR)
        m = soft_blur(wr[..., 3] / 255, 0.8)
        sh = np.roll(soft_blur(m, max(1.0, 0.01 * s)), (int(0.006 * s), int(0.006 * s)), axis=(0, 1))
        img *= (1 - 0.35 * sh)[..., None]
        # match the scene's brightness, so the object looks lit by the same light
        lum = float(img.mean()) / 120.0
        blend(m, wr[..., :3] * np.clip(lum, 0.5, 1.25) * rng.uniform(0.9, 1.1))
        return m >= 0.5
    # tea light in a ribbed glass: glass ring, metal cup, wax, a flame and its warm glow
    r = U(rng, dc["candle_r"]) * s
    blend(soft_blur(ell(r), r * 0.05), img * 1.12 + 12)
    for k in range(3):
        blend(soft_blur(ell(r, 0.95 - 0.08 * k, max(1, int(r * 0.04))), 1.0), np.full(3, 230, np.float32), 0.35)
    cup = soft_blur(ell(r, 0.7), r * 0.03)
    blend(cup, np.full(3, rng.uniform(150, 200), np.float32))
    blend(soft_blur(ell(r, 0.6), r * 0.03), np.array([215, 230, 240], np.float32))
    if rng.random() < 0.8:
        glow = soft_blur(ell(r, 0.6), r * 0.5) * rng.uniform(0.15, 0.4)
        img += (np.array([150, 215, 255], np.float32) * glow[..., None])
        blend(soft_blur(ell(r, 0.12), r * 0.04), np.array([200, 245, 255], np.float32))
    return cup >= 0.5


LAYOUTS = {"row": layout_row, "scattered": layout_scattered, "pile": layout_pile, "large": layout_large,
           "grid": layout_grid}


# ---------------------------------------------------------------- rendering helpers


def background(rng, cfg, hs, w, h):
    """Warp a random crop/zoom/rotation/flip of a background photo into the final image."""
    b = cfg["background"]
    photo = cv2.imread(str(G["bgs"][rng.integers(len(G["bgs"]))]), cv2.IMREAD_COLOR)
    if rng.random() < b["p_flip"]:
        photo = cv2.flip(photo, 1)
    ph, pw = photo.shape[:2]
    corners = np.array([[0, 0], [w, 0], [w, h], [0, h]], np.float64)
    fp = apply_h(np.linalg.inv(hs), corners)  # frame footprint in scene coords
    beta = rng.uniform(0, 360)
    k = U(rng, b["zoom"])
    rot = apply_h(R(beta), fp - fp.mean(axis=0))
    ext = rot.max(axis=0) - rot.min(axis=0)
    fit = min(pw / ext[0], ph / ext[1])
    if k > fit:
        k = max(b["min_zoom"], fit)
    if k > 1.3:  # minify through the pyramid to avoid aliasing
        photo = cv2.pyrDown(photo)
        ph, pw = photo.shape[:2]
        k /= 2
    lo, hi = rot.min(axis=0) * k, rot.max(axis=0) * k
    pc = []
    for a, bnd, size in ((lo[0], hi[0], pw), (lo[1], hi[1], ph)):
        if bnd - a < size:
            pc.append(rng.uniform(-a, max(-a, size - bnd)))
        else:
            pc.append((size - (a + bnd)) / 2)
    bmat = T(pc[0], pc[1]) @ S(k) @ R(beta) @ T(*(-fp.mean(axis=0)))  # scene -> photo
    m = hs @ np.linalg.inv(bmat)
    return cv2.warpPerspective(photo, m, (w, h), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_REFLECT_101), photo


def card_appearance(rng, cfg, rgb):
    """Per-card brightness/colour jitter and optional glare (rgb float32, in place)."""
    c = cfg["card"]
    gain = U(rng, c["brightness"]) * (1 + rng.uniform(-1, 1, 3) * c["color_jitter"])
    rgb *= gain.astype(np.float32)
    if rng.random() < c["p_glare"]:
        h, w = rgb.shape[:2]
        g = np.zeros((h, w), np.float32)
        r = U(rng, c["glare_size"]) * w
        cv2.ellipse(g, (int(rng.uniform(0, w)), int(rng.uniform(0, h))),
                    (int(r), int(r * rng.uniform(0.3, 1.0))), rng.uniform(0, 180), 0, 360, 1.0, -1)
        g = soft_blur(g, max(1.0, r * 0.4)) * U(rng, c["glare_strength"])
        rgb += (255 - rgb) * g[..., None]


def capsule_mask(shape, p0, p1, width):
    m = np.zeros(shape, np.uint8)
    cv2.line(m, tuple(int(v) for v in p0), tuple(int(v) for v in p1), 255, max(1, int(width)), cv2.LINE_AA)
    return m


def draw_occluder(rng, cfg, img, target, card_w, photo):
    """Draw one occluder near `target` (x, y) into img (float32). Returns its bool mask."""
    o = cfg["occluders"]
    h, w = img.shape[:2]
    kind = pick(rng, o["weights"])
    ang = rng.uniform(0, 2 * np.pi)
    d = np.array([np.cos(ang), np.sin(ang)])
    tgt = np.asarray(target) + rng.normal(0, 0.3, 2) * card_w
    if kind == "finger":
        fw = U(rng, o["finger_w"]) * card_w
        tip = tgt
        # fingers reach in from the nearest image edge (roughly)
        dists = {(-1, 0): tip[0], (1, 0): w - tip[0], (0, -1): tip[1], (0, 1): h - tip[1]}
        edge = np.array(min(dists, key=dists.get), np.float64)
        ang = np.arctan2(edge[1], edge[0]) + rng.uniform(-0.6, 0.6)
        d = np.array([np.cos(ang), np.sin(ang)])
        base = tip + d * 2 * max(h, w)
        nrm = np.array([-d[1], d[0]])
        m = capsule_mask((h, w), tip, base, fw).astype(np.float32) / 255
        nails = [(tip, fw)]
        for k in range(int(rng.choice([0, 0, 1, 2, 3]))):  # more fingers of the same hand
            side = 1 if k % 2 == 0 else -1
            off = nrm * fw * 1.05 * side * (1 + k // 2)
            back = d * fw * rng.uniform(0.3, 1.2) * (1 + k // 2)
            fwk = fw * rng.uniform(0.85, 1.0)
            m = np.maximum(m, capsule_mask((h, w), tip + off + back, base + off, fwk) / 255.0)
            nails.append((tip + off + back, fwk))
        col = np.array(SKIN_TONES[rng.integers(len(SKIN_TONES))], np.float32) * rng.uniform(0.85, 1.1)
        dist = cv2.distanceTransform((m > 0.5).astype(np.uint8), cv2.DIST_L2, 3)
        shade = 0.7 + 0.3 * np.clip(dist / (fw * 0.35 + 1e-6), 0, 1)
        tex = col[None, None, :] * shade[..., None]
        # low-frequency skin blotches + knuckle creases
        blot = soft_blur(rng.normal(0, 1, (h, w)).astype(np.float32), fw * 0.4)
        blot /= blot.std() + 1e-6
        tex *= (1 + 0.04 * blot)[..., None]
        for p, fwk in nails:
            for kd in (rng.uniform(0.9, 1.2), rng.uniform(1.9, 2.4)):
                c = p + d * fwk * kd
                q = np.array([-d[1], d[0]]) * fwk * 0.35
                cv2.line(tex, tuple((c - q).astype(int)), tuple((c + q).astype(int)), tuple(float(v) * 0.82 for v in col),
                         max(1, int(fwk * 0.06)), cv2.LINE_AA)
        if rng.random() < 0.6:  # finger nails
            nm = np.zeros((h, w), np.float32)
            ang_deg = float(np.rad2deg(ang))
            for p, fwk in nails:
                c = p + d * fwk * 0.32
                cv2.ellipse(nm, (int(c[0]), int(c[1])), (max(1, int(fwk * 0.3)), max(1, int(fwk * 0.36))), ang_deg,
                            0, 360, 1.0, -1, cv2.LINE_AA)
            nm = soft_blur(nm, max(0.5, fw * 0.04)) * 0.45
            tex = tex + (np.array([215, 215, 245], np.float32) - tex) * nm[..., None]
        # soft contact shadow
        sh = soft_blur(m, fw * 0.3)
        sh = np.roll(sh, (int(fw * 0.15), int(fw * 0.15)), axis=(0, 1))
        img *= (1 - 0.35 * sh)[..., None]
    elif kind == "patch":
        sz = U(rng, o["patch_size"]) * card_w
        pts = tgt + rng.normal(0, 0.5, (7, 2)) * sz
        m = np.zeros((h, w), np.uint8)
        cv2.fillPoly(m, [cv2.convexHull(pts.astype(np.int32))], 255, cv2.LINE_AA)
        m = m.astype(np.float32) / 255
        sc = rng.uniform(0.5, 1.5)
        src = cv2.resize(photo, None, fx=sc, fy=sc, interpolation=cv2.INTER_AREA)
        if src.shape[0] < h or src.shape[1] < w:
            src = cv2.resize(src, (max(w, src.shape[1]), max(h, src.shape[0])))
        y0, x0 = rng.integers(0, src.shape[0] - h + 1), rng.integers(0, src.shape[1] - w + 1)
        tex = src[y0 : y0 + h, x0 : x0 + w].astype(np.float32)
    else:  # pen
        L, pw_ = U(rng, o["pen_len"]) * card_w, U(rng, o["pen_w"]) * card_w
        p0, p1 = tgt - d * L / 2, tgt + d * L / 2
        m = np.zeros((h, w), np.uint8)
        nrm = np.array([-d[1], d[0]]) * pw_ / 2
        body = np.array([p0 + nrm, p1 - d * pw_ + nrm, p1, p1 - d * pw_ - nrm, p0 - nrm])
        cv2.fillPoly(m, [body.astype(np.int32)], 255, cv2.LINE_AA)
        m = m.astype(np.float32) / 255
        col = np.array(PEN_COLORS[rng.integers(len(PEN_COLORS))], np.float32)
        tex = np.empty((h, w, 3), np.float32)
        tex[:] = col
        hl = capsule_mask((h, w), p0 + nrm * 0.3, p1 - d * pw_ + nrm * 0.3, max(1, pw_ * 0.2)).astype(np.float32) / 255
        tex += (255 - tex) * 0.4 * hl[..., None]
        sh = soft_blur(m, max(1.0, pw_ * 0.5))
        sh = np.roll(sh, (int(pw_ * 0.4), int(pw_ * 0.4)), axis=(0, 1))
        img *= (1 - 0.4 * sh)[..., None]
    img[:] = img * (1 - m[..., None]) + tex * m[..., None]
    return m >= 0.5


def soft_shadow(rng, cfg, h, w):
    """Large soft multiplicative shadow mask in [0,1]: gradient, blob, hand or phone."""
    kind = rng.choice(["gradient", "blob", "hand", "phone"], p=[0.3, 0.2, 0.3, 0.2])
    m = np.zeros((h, w), np.float32)
    s = min(h, w)
    if kind == "gradient":
        a = rng.uniform(0, 2 * np.pi)
        yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
        t = ((xx - w / 2) * np.cos(a) + (yy - h / 2) * np.sin(a)) / (0.5 * max(h, w))
        m = np.clip((t - rng.uniform(-0.5, 0.5)) / rng.uniform(0.2, 0.8), 0, 1)
        return m
    c = np.array([rng.uniform(0, w), rng.uniform(0, h)])
    if kind == "blob":
        cv2.ellipse(m, tuple(c.astype(int)), (int(s * rng.uniform(0.1, 0.4)), int(s * rng.uniform(0.1, 0.4))),
                    rng.uniform(0, 180), 0, 360, 1.0, -1)
    elif kind == "hand":
        a = rng.uniform(0, 360)
        palm = s * rng.uniform(0.15, 0.3)
        cv2.ellipse(m, tuple(c.astype(int)), (int(palm), int(palm * 0.8)), a, 0, 360, 1.0, -1)
        for k in range(4):
            fa = np.deg2rad(a - 30 + k * 20)
            p0 = c + np.array([np.cos(fa), np.sin(fa)]) * palm * 0.7
            p1 = c + np.array([np.cos(fa), np.sin(fa)]) * palm * rng.uniform(1.6, 2.1)
            cv2.line(m, tuple(p0.astype(int)), tuple(p1.astype(int)), 1.0, int(palm * 0.3))
        # arm leaving the frame
        p1 = c - np.array([np.cos(np.deg2rad(a)), np.sin(np.deg2rad(a))]) * s * 2
        cv2.line(m, tuple(c.astype(int)), tuple(p1.astype(int)), 1.0, int(palm * 1.1))
    else:  # phone held above the table
        pw_, ph_ = s * rng.uniform(0.25, 0.45), s * rng.uniform(0.5, 0.9)
        box = cv2.boxPoints(((float(c[0]), float(c[1])), (pw_, ph_), rng.uniform(0, 180)))
        cv2.fillPoly(m, [box.astype(np.int32)], 1.0)
    return soft_blur(m, s * rng.uniform(0.02, 0.08))


def glare_streaks(rng, sc, img, targets=()):
    """photo.streaks: specular reflections of a lamp on a varnished table / glossy cards: long soft
    bands with a brighter core (or elliptical blobs), often across a card, partly washing out its
    print. Blended towards warm white (in place)."""
    h, w = img.shape[:2]
    s = min(h, w)
    col = np.array([228, 242, 255], np.float32)  # BGR, warm lamp white
    total = np.zeros((h, w), np.float32)
    for _ in range(RI(rng, sc["n"])):
        if len(targets) and rng.random() < sc["on_card"]:
            c = np.asarray(targets[int(rng.integers(len(targets)))], np.float64) + rng.normal(0, 0.04 * s, 2)
        else:
            c = np.array([rng.uniform(0, w), rng.uniform(0, h)])
        ang = rng.uniform(0, np.pi)
        d = np.array([np.cos(ang), np.sin(ang)])
        if rng.random() < sc["p_blob"]:
            r = U(rng, sc["blob_size"]) * s
            ax = (max(1, int(r)), max(1, int(r * rng.uniform(0.25, 0.8))))
            halo, core = np.zeros((h, w), np.float32), np.zeros((h, w), np.float32)
            cv2.ellipse(halo, (int(c[0]), int(c[1])), ax, float(np.rad2deg(ang)), 0, 360, 1.0, -1)
            cv2.ellipse(core, (int(c[0]), int(c[1])), (max(1, ax[0] // 2), max(1, ax[1] // 2)),
                        float(np.rad2deg(ang)), 0, 360, 1.0, -1)
            g = 0.5 * soft_blur(halo, r * 0.5) + 0.5 * soft_blur(core, r * 0.12)
        else:
            L, wd = U(rng, sc["length"]) * s, U(rng, sc["width"]) * s
            p0, p1 = c - d * L / 2, c + d * L / 2
            halo = capsule_mask((h, w), p0, p1, wd).astype(np.float32) / 255
            core = capsule_mask((h, w), p0, p1, max(1.0, wd * 0.3)).astype(np.float32) / 255
            g = 0.65 * soft_blur(halo, wd * 0.7) + 0.35 * soft_blur(core, max(0.5, wd * 0.25))
            yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
            t = ((xx - c[0]) * d[0] + (yy - c[1]) * d[1]) / (L / 2)
            g *= np.exp(-(t ** 2) * rng.uniform(0.5, 2.5))  # fades out towards the ends
        g *= U(rng, sc["strength"]) / max(float(g.max()), 1e-6)
        total = np.maximum(total, g)
    img += (col - img) * total[..., None]


def photometric(rng, cfg, img, hs=None, targets=(), info=None):
    """Whole-image light and camera effects (in place, also returned). `hs` (scene -> image) and
    `targets` (card centres in the image) are used by depth_blur and streaks when configured. `info`
    (a dict) receives what blurs / dims the image, for readability_ok()."""
    info = {} if info is None else info
    p = cfg["photo"]
    h, w = img.shape[:2]
    if rng.random() < p["p_shadow"]:
        img *= (1 - U(rng, p["shadow_strength"]) * soft_shadow(rng, cfg, h, w))[..., None]
    if rng.random() < p["p_glare"]:
        g = np.zeros((h, w), np.float32)
        r = min(h, w) * rng.uniform(0.03, 0.15)
        cv2.ellipse(g, (int(rng.uniform(0, w)), int(rng.uniform(0, h))), (int(r), int(r * rng.uniform(0.3, 1))),
                    rng.uniform(0, 180), 0, 360, 1.0, -1)
        g = soft_blur(g, r * 0.5) * rng.uniform(0.3, 0.85)
        img += (255 - img) * g[..., None]
    sc = p.get("streaks")
    if sc and rng.random() < sc["p"]:
        glare_streaks(rng, sc, img, targets)
    # photo.bar: a dim, warm (yellow/orange) bar or restaurant light; its keys replace photo's
    bar = p.get("bar")
    if bar and rng.random() < bar["p"]:
        green = U(rng, bar.get("green", [1.0, 1.0]))
        p = {**p, **{k: v for k, v in bar.items() if k not in ("p", "green")}}
    else:
        green = 1.0
    t = U(rng, p["temperature"]) * p["temp_gain"]
    img *= np.array([1 - t, (1 - 0.1 * abs(t)) * green, 1 + t], np.float32)  # BGR: warm = more red, less blue
    info["brightness"] = U(rng, p["brightness"])
    img *= info["brightness"]
    mean = float(img.mean())
    img[:] = (img - mean) * U(rng, p["contrast"]) + mean
    gray = img.mean(axis=2, keepdims=True)
    img[:] = gray + (img - gray) * U(rng, p["saturation"])
    if rng.random() < p["p_vignette"]:
        yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
        r2 = ((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2
        img *= (1 - U(rng, p["vignette"]) * np.clip(r2 / 2, 0, 1))[..., None]
    db = p.get("depth_blur")
    if db and hs is not None and rng.random() < db["p"]:
        # shallow depth of field: sharp where the table is as far as at the centre (focus), blurrier
        # the more nearer / farther it is (full blur at full_at x / 1/full_at x the centre's scale)
        amount = np.clip(np.abs(np.log(local_scale(hs, w, h))) / np.log(db["full_at"]), 0, 1)
        info["depth_sigma"] = U(rng, db["sigma"])
        info["depth_amount"] = amount
        blurred = cv2.GaussianBlur(img, (0, 0), info["depth_sigma"])
        img[:] = img + (blurred - img) * amount[..., None]
    if rng.random() < p["p_defocus"]:
        info["defocus_sigma"] = U(rng, p["defocus_sigma"])
        img[:] = cv2.GaussianBlur(img, (0, 0), info["defocus_sigma"])
    if rng.random() < p["p_motion"]:
        n = RI(rng, p["motion_len"])
        info["motion_len"] = n
        k = np.zeros((n, n), np.float32)
        k[n // 2, :] = 1
        k = cv2.warpAffine(k, cv2.getRotationMatrix2D((n / 2 - 0.5, n / 2 - 0.5), rng.uniform(0, 180), 1), (n, n))
        img[:] = cv2.filter2D(img, -1, k / max(k.sum(), 1e-6))
    sigma = U(rng, p["noise_sigma"])
    info["noise_sigma"] = sigma
    if sigma > 0:
        noise = rng.normal(0, sigma, (h, w, 1)).astype(np.float32)
        if rng.random() < p["p_chroma_noise"]:
            noise = noise + rng.normal(0, sigma * 0.5, (h, w, 3)).astype(np.float32)
        img += noise
    return img


def readability_ok(lab, info, center, width_px) -> bool:
    """labels: is a card of this width (image px) at `center` readable after the photometric
    effects in `info`? Too small (min_card_w), too blurred for its size (effective blur sigma >
    max_blur_rel x width; defocus, depth blur at its place and motion add up) or too small for a
    dim, noisy image (noise / brightness > noisy_sigma needs noisy_min_card_w): no label, the card
    stays in the image as unlabelled clutter, as in the real labels."""
    if width_px < lab.get("min_card_w", 0):
        return False
    if lab.get("max_blur_rel"):
        var = info.get("defocus_sigma", 0.0) ** 2 + (info.get("motion_len", 0) / 3.0) ** 2
        amt = info.get("depth_amount")
        if amt is not None:
            hh, ww = amt.shape
            x, y = (int(np.clip(round(v), 0, m - 1)) for v, m in zip(center, (ww, hh)))
            var += (float(amt[y, x]) * info["depth_sigma"]) ** 2
        if np.sqrt(var) > lab["max_blur_rel"] * width_px:
            return False
    if lab.get("noisy_sigma") and info.get("noise_sigma", 0.0) / max(info.get("brightness", 1.0), 1e-3) > lab["noisy_sigma"]:
        return width_px >= lab["noisy_min_card_w"]
    return True


# ---------------------------------------------------------------- one image


def generate(task):
    idx, seed, split, out = task
    cfg = G["cfg"]
    rng = np.random.default_rng([seed, idx])

    # image size
    ic = cfg["image"]
    long_ = RI(rng, ic["long_side"])
    asp = pick(rng, ic["aspects"])
    a, b = (int(v) for v in asp.split(":"))
    short = int(round(long_ * a / b / 2)) * 2
    w, h = (short, long_) if rng.random() < ic["p_portrait"] else (long_, short)

    ref = G["cutouts"][G["classes"][0]][0]
    aspect = ref.shape[1] / ref.shape[0]  # card w / h
    mode = pick(rng, cfg["layout_weights"])
    cards = LAYOUTS[mode](rng, cfg, aspect, w, h)

    hs = camera_homography(rng, cfg, w, h)
    fr = cfg.get("far_row")
    if fr and mode in fr.get("layouts", ["row"]) and cards and rng.random() < fr["p"]:
        cards = far_row(rng, cfg, aspect, w, h, hs, float(np.median([c_[3] for c_ in cards]))) + cards
    bg, photo = background(rng, cfg, hs, w, h)
    img = bg.astype(np.float32)

    # global light direction for card drop shadows
    la = rng.uniform(0, 2 * np.pi)
    ldir = np.array([np.cos(la), np.sin(la)])
    cc = cfg["card"]
    shadow_k = (U(rng, cc["shadow_strength"]), U(rng, cc["shadow_offset"]), U(rng, cc["shadow_blur"]))
    thr = cfg["labels"]["alpha_threshold"]

    rendered = []  # (cls, x0, y0, mask, full_area, center_xy, width_px)
    for cls, cx, cy, cw_scene, ang in cards:
        variants = G["cutouts"][cls]
        vi = int(rng.choice(len(variants), p=G["variant_p"][cls])) if len(variants) > 1 else 0
        rgba = variants[vi]
        if cls in G["number"] and rng.random() < cfg["text"]["p"]:
            inner = G["variant_inner"][cls][vi]
            # (inner only passed when set: lang_test.py swaps in a 3-argument randomize_text)
            rgba = randomize_text(rng, rgba, cfg, inner) if inner else randomize_text(rng, rgba, cfg)
        ch0, cw0 = rgba.shape[:2]
        a_mat = T(cx, cy) @ R(ang) @ S(cw_scene / cw0) @ T(-cw0 / 2, -ch0 / 2)
        hf = hs @ a_mat
        corners0 = np.array([[0, 0, 1], [cw0, 0, 1], [cw0, ch0, 1], [0, ch0, 1]], np.float64)
        if (corners0 @ hf.T)[:, 2].min() <= 1e-6:  # (partly) beyond the horizon: not in view
            continue
        quad = apply_h(hf, corners0[:, :2])
        edges = np.linalg.norm(np.roll(quad, -1, axis=0) - quad, axis=1)
        smax = max(edges[0] / cw0, edges[2] / cw0, edges[1] / ch0, edges[3] / ch0)
        r = min(1.0, smax * 1.25)
        if r < 1.0:
            rgba = cv2.resize(rgba, (max(2, int(round(cw0 * r))), max(2, int(round(ch0 * r)))), interpolation=cv2.INTER_AREA)
            hf = hf @ S(cw0 / rgba.shape[1], ch0 / rgba.shape[0])
        rgb = rgba[..., :3].astype(np.float32)
        card_appearance(rng, cfg, rgb)
        rgba = np.dstack([np.clip(rgb, 0, 255), rgba[..., 3].astype(np.float32)])
        area_full = poly_area(quad)
        width_px = np.sqrt(area_full * aspect)
        margin = int(width_px * (shadow_k[1] + 3 * shadow_k[2])) + 2
        x0 = max(0, int(np.floor(quad[:, 0].min())) - margin)
        y0 = max(0, int(np.floor(quad[:, 1].min())) - margin)
        x1 = min(w, int(np.ceil(quad[:, 0].max())) + margin + 1)
        y1 = min(h, int(np.ceil(quad[:, 1].max())) + margin + 1)
        center = apply_h(hf, [[rgba.shape[1] / 2, rgba.shape[0] / 2]])[0]
        if x1 - x0 < 2 or y1 - y0 < 2:
            rendered.append((cls, 0, 0, None, area_full, center, width_px, None))
            continue
        warped = cv2.warpPerspective(rgba, T(-x0, -y0) @ hf, (x1 - x0, y1 - y0), flags=cv2.INTER_LINEAR,
                                     borderMode=cv2.BORDER_CONSTANT, borderValue=0)
        alpha = warped[..., 3] / 255.0
        key = None
        kr = cfg["labels"].get("key_region")
        if kr:  # where the card's value is printed (the big digit / the action's name)
            km = np.zeros(rgba.shape[:2], np.float32)
            kh, kw = km.shape
            km[int(kr[1] * kh) : int(kr[3] * kh), int(kr[0] * kw) : int(kr[2] * kw)] = 1.0
            key = cv2.warpPerspective(km, T(-x0, -y0) @ hf, (x1 - x0, y1 - y0), flags=cv2.INTER_LINEAR,
                                      borderMode=cv2.BORDER_CONSTANT, borderValue=0) >= 0.5
        sh = soft_blur(alpha, width_px * shadow_k[2])
        off = (ldir * width_px * shadow_k[1]).round().astype(int)
        sh = np.roll(sh, (off[1], off[0]), axis=(0, 1))
        roi = img[y0:y1, x0:x1]
        roi *= (1 - shadow_k[0] * sh)[..., None]
        roi[:] = roi * (1 - alpha[..., None]) + warped[..., :3] * alpha[..., None]
        rendered.append((cls, x0, y0, alpha >= thr, area_full, center, width_px, key))

    occupied = np.zeros((h, w), bool)
    # table clutter (glasses, phones, tea lights) on top of the cards
    dc = cfg.get("distractors")
    if dc and rng.random() < dc["p_image"]:
        targets = [r_[5] for r_ in rendered if r_[3] is not None]
        ref_w = float(np.median([r_[6] for r_ in rendered])) if rendered else 0.1 * min(w, h)
        for _ in range(RI(rng, dc["n"])):
            occupied |= draw_distractor(rng, dc, img, targets, ref_w)

    # occluders on top of everything
    oc = cfg["occluders"]
    inside = [r_ for r_ in rendered if r_[3] is not None]
    if inside and rng.random() < oc["p_image"]:
        for _ in range(RI(rng, oc["n"])):
            t = inside[rng.integers(len(inside))]
            occupied |= draw_occluder(rng, cfg, img, t[5], t[6], photo)

    # visible masks, top card first
    lab = cfg["labels"]
    labels, dropped = [], 0
    for cls, x0, y0, mask, area_full, center, width_px, key in reversed(rendered):
        if mask is None:
            dropped += 1
            continue
        mh, mw = mask.shape
        occ = occupied[y0 : y0 + mh, x0 : x0 + mw]
        vis = mask & ~occ
        key_vis = int((key & ~occ).sum()) if key is not None else None
        occ |= mask
        n_vis = int(vis.sum())
        if n_vis < lab["min_visible"] * area_full:
            dropped += 1
            continue
        if key is not None:
            # the printed value must show: its area (key_region share of the full card) visible enough
            kr = lab["key_region"]
            if key_vis < lab["min_key_visible"] * area_full * (kr[2] - kr[0]) * (kr[3] - kr[1]):
                dropped += 1
                continue
        ys = np.flatnonzero(vis.any(axis=1))
        xs = np.flatnonzero(vis.any(axis=0))
        bx0, bx1 = x0 + xs[0], x0 + xs[-1] + 1
        by0, by1 = y0 + ys[0], y0 + ys[-1] + 1
        if min(bx1 - bx0, by1 - by0) < lab["min_box"]:
            dropped += 1
            continue
        labels.append((G["classes"].index(cls), bx0, by0, bx1, by1, center, width_px))

    info = {}
    img = photometric(rng, cfg, img, hs, [r_[5] for r_ in rendered if r_[3] is not None], info)
    readable = [lb for lb in labels if readability_ok(lab, info, lb[5], lb[6])]
    dropped += len(labels) - len(readable)
    labels = [lb[:5] for lb in readable]
    q = RI(rng, cfg["jpeg_quality"])
    ok, buf = cv2.imencode(".jpg", np.clip(img, 0, 255).astype(np.uint8), [cv2.IMWRITE_JPEG_QUALITY, q])
    if not ok:
        raise RuntimeError("jpeg encode failed")
    name = f"{idx:06d}"
    (out / "images" / split / f"{name}.jpg").write_bytes(buf.tobytes())
    with open(out / "labels" / split / f"{name}.txt", "w") as f:
        for c, bx0, by0, bx1, by1 in labels:
            f.write(f"{c} {(bx0 + bx1) / 2 / w:.6f} {(by0 + by1) / 2 / h:.6f} {(bx1 - bx0) / w:.6f} {(by1 - by0) / h:.6f}\n")
    return idx, mode, [c for c, *_ in labels], len(cards), dropped


# ---------------------------------------------------------------- main


def prepare_out(out: Path):
    """Wipe `out` if it is ours (has the marker) or empty; refuse anything else."""
    out = out.resolve()
    protected = {Path("/"), Path.home().resolve(), ML, ML.parent, ML / "out", ML / "data", ML / "config", ML / "scripts"}
    if out in protected or out in ML.parents:
        raise SystemExit(f"refusing to use {out} as output dir")
    if out.exists():
        if not out.is_dir():
            raise SystemExit(f"{out} exists and is not a directory")
        if any(out.iterdir()) and not (out / MARKER).exists():
            raise SystemExit(f"{out} is not empty and was not created by gen_synth.py; refusing to wipe it")
        shutil.rmtree(out)
    for split in ("train", "val"):
        (out / "images" / split).mkdir(parents=True)
        (out / "labels" / split).mkdir(parents=True)
    (out / MARKER).write_text("created by ml/scripts/gen_synth.py; this directory is wiped on every run\n")
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--count", type=int, default=None, help="number of images (default: synth.yaml count)")
    ap.add_argument("--val-frac", type=float, default=None, help="validation fraction (default 0.1)")
    ap.add_argument("--seed", type=int, default=None, help="random seed (default: synth.yaml seed)")
    ap.add_argument("--out", type=Path, default=None, help=f"output dir (default: the synth config's `out`, "
                    f"else {DEFAULT_OUT})")
    ap.add_argument("--workers", type=int, default=max(1, (mp.cpu_count() or 2) - 1))
    ap.add_argument("--config", type=Path, default=SYNTH_CONFIG)
    args = ap.parse_args()

    cfg = load_synth_config(args.config)
    cards_cfg = load_yaml(cards_config_path(cfg))
    classes = cards_cfg["classes"]
    count = args.count if args.count is not None else int(cfg["count"])
    val_frac = args.val_frac if args.val_frac is not None else float(cfg.get("val_frac", 0.1))
    seed = args.seed if args.seed is not None else int(cfg["seed"])

    load_cutouts(classes, cfg)  # fail early
    check_pairs(classes, cfg)
    vp, _ = variant_table(classes, cfg)
    cp = class_probs(classes, cfg)
    if cp.max() - cp.min() > 1e-9:
        print("class pick rates: " + ", ".join(f"{c} {q:.1%}" for c, q in zip(classes, cp)))
    for c, p in vp.items():
        if len(p) > 1:
            src = [f"{f.parent.name}/{f.stem}" for f in cutout_files(classes, cfg)[c]]
            print(f"variants {c}: " + ", ".join(f"{s} {q:.0%}" for s, q in zip(src, p)))
    bgs = prepare_backgrounds(cfg, args.workers)
    out = prepare_out(args.out if args.out is not None else (ML / cfg["out"] if cfg.get("out") else DEFAULT_OUT))

    n_val = int(round(count * val_frac))
    val = set(np.random.default_rng(seed).permutation(count)[:n_val].tolist())
    tasks = [(i, seed, "val" if i in val else "train", out) for i in range(count)]

    t0 = time.time()
    hist, modes = Counter(), Counter()
    placed = dropped = 0
    ctx = mp.get_context("spawn")
    with ctx.Pool(args.workers, initializer=init_worker, initargs=(cfg, cards_cfg, bgs)) as pool:
        for k, (_, mode, cls_ids, n_cards, n_drop) in enumerate(pool.imap_unordered(generate, tasks, chunksize=2), 1):
            hist.update(cls_ids)
            modes[mode] += 1
            placed += n_cards
            dropped += n_drop
            if k % 100 == 0 or k == count:
                el = time.time() - t0
                print(f"  {k}/{count}  {k / el:.1f} img/s", flush=True)
    el = time.time() - t0

    ds = {"path": str(out), "train": "images/train", "val": "images/val", "names": dict(enumerate(classes))}
    with open(out / "dataset.yaml", "w") as f:
        f.write("# generated by scripts/gen_synth.py\n")
        yaml.safe_dump(ds, f, sort_keys=False, allow_unicode=True)

    total = sum(hist.values())
    print(f"\n{count} images ({count - n_val} train / {n_val} val) in {el:.1f}s = {count / el:.1f} img/s "
          f"with {args.workers} workers -> {out}")
    print("layouts: " + ", ".join(f"{m} {n}" for m, n in modes.most_common()))
    print(f"cards placed {placed}, labeled {total}, dropped (hidden/outside/tiny) {dropped}")
    print("per-class instances:")
    mx = max(hist.values()) if hist else 1
    for i, c in enumerate(classes):
        n = hist.get(i, 0)
        print(f"  {i:2d} {c:14s} {n:6d}  {'#' * int(round(40 * n / mx))}")
    if hist:
        v = np.array([hist.get(i, 0) for i in range(len(classes))])
        print(f"  min {v.min()}  max {v.max()}  mean {v.mean():.1f}  (max/min {v.max() / max(v.min(), 1):.2f})")


if __name__ == "__main__":
    main()
