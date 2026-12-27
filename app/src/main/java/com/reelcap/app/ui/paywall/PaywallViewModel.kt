package com.reelcap.app.ui.paywall

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.EntitlementRepository
import com.reelcap.app.data.PaywallProducts
import com.reelcap.app.data.Plan
import com.reelcap.app.data.PlanOffer
import com.reelcap.app.data.PurchaseEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PaywallViewModel @Inject constructor(private val entitlements: EntitlementRepository) : ViewModel() {
    val products: StateFlow<PaywallProducts> = entitlements.products
    val events: StateFlow<PurchaseEvent?> = entitlements.events
    val isPro: StateFlow<Boolean> = entitlements.isPro
    val hasAi: StateFlow<Boolean> = entitlements.hasAi

    private val _selected = MutableStateFlow(Plan.AI)
    val selected: StateFlow<Plan> = _selected.asStateFlow()

    private val _restoreMessage = MutableStateFlow<String?>(null)
    val restoreMessage: StateFlow<String?> = _restoreMessage.asStateFlow()

    private val _restoring = MutableStateFlow(false)
    val restoring: StateFlow<Boolean> = _restoring.asStateFlow()

    fun select(plan: Plan) { _selected.value = plan }

    fun purchase(activity: Activity) {
        val offer: PlanOffer = products.value.offers.firstOrNull { it.plan == _selected.value } ?: products.value.offers.firstOrNull() ?: return
        com.reelcap.app.analytics.Analytics.event("purchase_start", offer.plan.name.lowercase())
        entitlements.launchPurchase(activity, offer)
    }

    fun restore() = viewModelScope.launch {
        _restoring.value = true
        com.reelcap.app.analytics.Analytics.event("restore_tapped")
        val result = entitlements.refreshPurchases()
        _restoring.value = false
        _restoreMessage.value = when (result) {
            true -> null
            false -> "No purchases found for this Google account."
            null -> "Couldn't reach Google Play. Check your connection and try again."
        }
    }

    fun retry() = entitlements.retry()
    fun consumeEvent() = entitlements.consumeEvent()
    fun clearRestoreMessage() { _restoreMessage.value = null }
    fun debugUnlock() = entitlements.debugUnlock()
}
