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
    const val QUOTE_HISTORY = false
    const val CLIENT_SIGN_OFF = false
    const val PAYMENTS = false

    // Step 3 – Execute
    const val EXECUTION_STAGE = false
    const val TASKS = false
    const val CUT_LIST = true
    const val SNAG_LIST = false

    // App-wide
    const val RECYCLE_BIN = true
    const val BACKUP_RESTORE = true
}
