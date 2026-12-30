package com.vk.interiornotes

/**
 * Centralized feature / activity controls.
 * Flip any flag to `false` to hide that activity from the app UI.
 */
object FeatureFlags {
    // Step 1 – Plan
    const val FLOOR_PLAN = true
    const val SITE_CHECKLIST = true

    // Step 2 – Quote
    const val ESTIMATE = true
    const val ADD_QUOTE_ITEMS = true
    const val QUOTATION_PDF = true
    const val QUOTE_HISTORY = true
    const val CLIENT_SIGN_OFF = true
    const val PAYMENTS = true

    // Step 3 – Execute
    const val EXECUTION_STAGE = true
    const val TASKS = true
    const val CUT_LIST = true
    const val SNAG_LIST = true

    // App-wide
    const val RECYCLE_BIN = true
    const val BACKUP_RESTORE = true
}
