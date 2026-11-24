package net.moesli.scan7.ui.components

/*
 * One text size for a row of labels (Home's bottom buttons, SegmentedChoice): a lone auto-sized
 * label per button made "Join a game" much smaller than its neighbour, "Pattern" smaller than
 * "Face", and wrapping broke words ("Offi/ziell"). Labels shrink together and break only between
 * words. Plain Kotlin, JVM unit tested (LabelFitTest); the composables measure the texts.
 */

/** One button's label for [fitButtonRow]: [text], the width its label may take ([available]), and fixed [extra] width at full size that scales with it (the BETA tag). */
internal data class ButtonLabelSpec(val text: String, val available: Float, val extra: Float = 0f)

/** A row's fit: the common [scale] (≤ 1) of the label size and each label's text, with "\n" where it breaks between words. */
internal data class ButtonRowFit(val scale: Float, val texts: List<String>)

/**
 * One text size for a row of buttons: the largest scale (≤ 1) at which every label fits its
 * button, given [widthAt1] = a line's width at full size. A label that would have to shrink below
 * [ONE_LINE_MIN_SCALE] on one line breaks onto two lines between words (never inside a word)
 * when that lets it stay larger.
 */
internal fun fitButtonRow(labels: List<ButtonLabelSpec>, widthAt1: (String) -> Float, allowBreak: Boolean = true): ButtonRowFit {
    // No button at all (Home without Solo and Join: a Scanjo build without a radio).
    if (labels.isEmpty()) return ButtonRowFit(1f, emptyList())
    val options = labels.map { spec ->
        val oneLine = spec.scaleFor(widthAt1(spec.text))
        // A label with its own "\n" keeps its lines ([widthAt1] measures its widest line).
        val wrapped = if (allowBreak && '\n' !in spec.text) twoLines(spec.text, widthAt1) else null
        val twoLine = wrapped?.let { (text, width) -> text to spec.scaleFor(width) }
        if (oneLine >= ONE_LINE_MIN_SCALE || twoLine == null || twoLine.second <= oneLine) spec.text to oneLine else twoLine
    }
    val scale = options.minOf { it.second }
    // At the common size, a label that fits on one line stays on one line.
    val texts = labels.mapIndexed { i, spec ->
        if (spec.scaleFor(widthAt1(spec.text)) >= scale) spec.text else options[i].first
    }
    return ButtonRowFit(scale, texts)
}

/** True when a row (Solo | Join, a segmented choice) is better split: its common [scale] side by side is below [STACK_BELOW_SCALE]. */
internal fun shouldStack(sideBySide: ButtonRowFit): Boolean = sideBySide.scale < STACK_BELOW_SCALE

private fun ButtonLabelSpec.scaleFor(lineWidth: Float): Float {
    val full = lineWidth + extra
    return if (full <= 0f) 1f else (available / full).coerceAtMost(1f)
}

/** [text] broken at the space that makes its wider line narrowest: the text with "\n" and that width; `null` without a space. */
private fun twoLines(text: String, widthAt1: (String) -> Float): Pair<String, Float>? =
    text.indices.filter { text[it] == ' ' }
        .map { i -> text.substring(0, i) + "\n" + text.substring(i + 1) to maxOf(widthAt1(text.substring(0, i)), widthAt1(text.substring(i + 1))) }
        .minByOrNull { it.second }

/** Below this scale a label rather breaks between words than shrinks further on one line. */
internal const val ONE_LINE_MIN_SCALE = 0.8f

/** Below this common scale the Solo | Join halves are stacked full width. */
internal const val STACK_BELOW_SCALE = 0.6f
