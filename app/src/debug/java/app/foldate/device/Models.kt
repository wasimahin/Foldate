// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.device

/** Pure Kotlin (no Android imports) so rules and tests can use it on the JVM. */
enum class ModelFamily(val displayName: String) {
    FOLD8("Galaxy Z Fold 8"),
    FOLD8_ULTRA("Galaxy Z Fold 8 Ultra"),
    OTHER("Other device"),
}

/** Shape of the inner screen in its natural orientation. */
enum class InnerShape {
    /** Landscape-first, about 4:3. The Galaxy Z Fold 8. */
    WIDE,

    /** Portrait-first. The Galaxy Z Fold 8 Ultra. */
    TALL,
    UNKNOWN,
}

object KnownModels {
    // SM-F971U / SM-F971U1 are confirmed for the Fold 8 (Aspectly, Duo Fold Live, Duos).
    // SM-F976 is named as the Fold 8 Ultra by Duo Fold Live and ZFoldDuo, unverified: confirm in Phase 0.
    private val prefixes = listOf(
        "SM-F971" to ModelFamily.FOLD8,
        "SM-F976" to ModelFamily.FOLD8_ULTRA,
    )

    fun familyFor(model: String): ModelFamily? =
        prefixes.firstOrNull { model.uppercase().startsWith(it.first) }?.second

    fun defaultShape(family: ModelFamily): InnerShape = when (family) {
        ModelFamily.FOLD8 -> InnerShape.WIDE
        ModelFamily.FOLD8_ULTRA -> InnerShape.TALL
        ModelFamily.OTHER -> InnerShape.UNKNOWN
    }
}
