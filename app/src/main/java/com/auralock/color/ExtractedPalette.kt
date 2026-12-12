package com.auralock.color

import androidx.annotation.ColorInt

data class ExtractedPalette(
    @get:ColorInt val primary: Int,
    @get:ColorInt val secondary: Int,
    @get:ColorInt val accent: Int,
    @get:ColorInt val background: Int,
)
