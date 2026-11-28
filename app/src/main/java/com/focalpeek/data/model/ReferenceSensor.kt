package com.focalpeek.data.model

/**
 * 35 mm full-frame reference sensor used for equivalent focal lengths:
 * 36 x 24 mm, diagonal = sqrt(36^2 + 24^2) ~= 43.2666 mm.
 *
 * [DIAGONAL_MM] holds the exact IEEE 754 double of hypot(36, 24), so a body
 * with 36 x 24 mm dimensions gets a crop factor of exactly 1.0.
 */
object ReferenceSensor {
    const val WIDTH_MM = 36.0
    const val HEIGHT_MM = 24.0
    const val DIAGONAL_MM = 43.266615305567875
}
