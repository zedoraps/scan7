package net.moesli.scan7.ui.scan

import net.moesli.scan7.detection.Detection
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SKYJO_SLOTS
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.skyjo.skyjoSum
import net.moesli.scan7.training.TrainingOutcome

/*
 * Plain-Kotlin logic behind the Skyjo scan review (no Android/Compose): which detections are
 * cards, which count, the chips and the training outcome. Covered by JVM unit tests
 * (SkyjoScanLogicTest).
 */

/** One detection of the Skyjo detector: its [index] in the capture, [card] `null` = a face-down back. */
data class SkyjoDetected(val index: Int, val card: SkyjoCard?)

/** The detections that are Skyjo cards or backs (unknown labels skipped), in detection order. */
fun skyjoDetected(detections: List<Detection>): List<SkyjoDetected> =
    detections.mapIndexedNotNull { i, d ->
        when {
            d.label == Card.BACK.label -> SkyjoDetected(i, null)
            else -> SkyjoCard.fromLabel(d.label)?.let { SkyjoDetected(i, it) }
        }
    }

/** The face-up cards not [excluded]: what the round scores. */
fun skyjoIncluded(detected: List<SkyjoDetected>, excluded: Set<Int>): List<SkyjoCard> =
    detected.filter { it.index !in excluded }.mapNotNull { it.card }

/** Face-down cards not [excluded]: at the end of a round every card is turned over, so they need a look. */
fun skyjoFaceDown(detected: List<SkyjoDetected>, excluded: Set<Int>): Int =
    detected.count { it.card == null && it.index !in excluded }

/** More face-up cards than a grid holds: a neighbour's cards are in (OK waits until they are left out). */
fun skyjoOverLimit(detected: List<SkyjoDetected>, excluded: Set<Int>): Boolean =
    skyjoIncluded(detected, excluded).size > SKYJO_SLOTS

/** A review chip: [card] `null` = a back; [excluded] = left out (struck through, tap to include). */
data class SkyjoChip(val index: Int, val card: SkyjoCard?, val excluded: Boolean)

/** Review chips: values ascending, then backs; excluded ones stay in place so a tap brings them back. */
fun skyjoChips(detected: List<SkyjoDetected>, excluded: Set<Int>): List<SkyjoChip> =
    detected
        .sortedWith(compareBy({ it.card == null }, { it.card?.value ?: 0 }, { it.index }))
        .map { SkyjoChip(it.index, it.card, it.index in excluded) }

/**
 * The training sidecar's outcome of a confirmed Skyjo scan: the counted [cards], the backs still
 * in as ignored, the left-out detections' labels. [fromScan] = OK on the review, else saved via Fix.
 */
fun skyjoTrainingOutcome(
    cards: List<SkyjoCard>,
    detected: List<SkyjoDetected>,
    excluded: Set<Int>,
    labels: List<String>,
    fromScan: Boolean,
): TrainingOutcome = TrainingOutcome(
    kind = "scored",
    source = if (fromScan) "scan" else "manual_after_scan",
    cards = cards.map { it.label },
    ignored = List(skyjoFaceDown(detected, excluded)) { Card.BACK.label },
    points = cards.skyjoSum,
    excluded = excluded.sorted().mapNotNull { labels.getOrNull(it) },
)
