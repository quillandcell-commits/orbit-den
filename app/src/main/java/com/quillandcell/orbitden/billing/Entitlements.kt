package com.quillandcell.orbitden.billing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What's unlocked. Orbit Den ships PAID UPFRONT (decided Dec 2026): the purchase is the
 * Play Store price itself, so everything is unlocked and there is no billing SDK.
 *
 * The gate stays in one place so a future free + Pro edition would only need to feed
 * [isPro] from Play Billing; every Pro-gated feature already asks here.
 */
object Entitlements {
    const val PAID_UPFRONT = true
    const val FREE_SLOTS = 1   // only used if a free edition is ever built

    private val _pro = MutableStateFlow(PAID_UPFRONT)
    val isPro: StateFlow<Boolean> = _pro.asStateFlow()
}
