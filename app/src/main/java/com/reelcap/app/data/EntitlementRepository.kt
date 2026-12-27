package com.reelcap.app.data

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.reelcap.app.BuildConfig
import com.reelcap.app.di.AppScope
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** What the paywall sells: Pro by the year or month, or the AI plan (Pro plus the chat, monthly). */
enum class Plan { YEARLY, MONTHLY, AI }

data class PlanOffer(
    val plan: Plan,
    val price: String,
    val periodLabel: String,
    val trialLabel: String?,
    val monthlyEquivalent: String?,
    /** Null only for the sample plans a test build shows when Play has nothing to sell it. */
    val details: ProductDetails?,
    val offerToken: String?,
)

/** The AI plan as Play sells it. */
data class AiOffer(val price: String, val trialLabel: String?, val details: ProductDetails, val offerToken: String?)

data class PaywallProducts(val loading: Boolean = true, val offers: List<PlanOffer> = emptyList(), val error: String? = null)

sealed interface PurchaseEvent {
    data object Success : PurchaseEvent
    data object Cancelled : PurchaseEvent
    data class Error(val message: String) : PurchaseEvent
}

/** Google Play Billing: Pro and AI plan subscriptions, product prices, restore. */
@Singleton
class EntitlementRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    @AppScope private val scope: CoroutineScope,
) : PurchasesUpdatedListener {

    /** Pro: bought (or unlocked in a test build), or free access switched on over the air. */
    private val _isPro = MutableStateFlow(false)
    val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    /** Bought through Play (or unlocked in a test build). */
    private val paid = MutableStateFlow(false)

    /** Free access from ota/live.json is on for this build. */
    private val _freeAccess = MutableStateFlow(false)
    val freeAccess: StateFlow<Boolean> = _freeAccess.asStateFlow()

    /** The code for Google's reviewers was typed on this phone and is still the current one. */
    private val _reviewAccess = MutableStateFlow(false)
    val reviewAccess: StateFlow<Boolean> = _reviewAccess.asStateFlow()

    private val aiPrefs = context.getSharedPreferences("ai_plan", Context.MODE_PRIVATE)
    private val aiPaid = MutableStateFlow(aiPrefs.getBoolean("active", false))
    private val _hasAi = MutableStateFlow(false)
    /** The AI plan is active (bought, or opened for testers by the free-access switch or a test build). */
    val hasAi: StateFlow<Boolean> = _hasAi.asStateFlow()
    private val _aiOffer = MutableStateFlow<AiOffer?>(null)
    val aiOffer: StateFlow<AiOffer?> = _aiOffer.asStateFlow()
    /** The active Pro subscription, so buying the AI plan replaces it instead of charging twice. */
    private var proSubToken: String? = null

    /** True once we have either a cached answer or a fresh one from Play. */
    private val _resolved = MutableStateFlow(false)
    val resolved: StateFlow<Boolean> = _resolved.asStateFlow()

    private val _products = MutableStateFlow(PaywallProducts())
    val products: StateFlow<PaywallProducts> = _products.asStateFlow()

    private val _events = MutableStateFlow<PurchaseEvent?>(null)
    val events: StateFlow<PurchaseEvent?> = _events.asStateFlow()

    private val debugPrefs = context.getSharedPreferences("debug", Context.MODE_PRIVATE)
    val debugUnlocked: Boolean get() = BuildConfig.TEST_TOOLS && debugPrefs.getBoolean("unlocked", false)

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private var lastRefresh = android.os.SystemClock.elapsedRealtime()

    init {
        scope.launch { Live.config.collect { publish() } }
        scope.launch {
            val cached = settings.current().cachedPro
            paid.value = cached || debugUnlocked
            publish()
            _resolved.value = true
            connectAndRefresh()
        }
    }

    /** Reads the live switch each time, so the answer never lags behind a fresh config or purchase. */
    private fun publish() {
        val free = Live.current.freeAccess.activeNow(Live.versionCode)
        val review = ReviewCode.opens(aiPrefs.getString("review", null), Live.current.reviewCode)
        _freeAccess.value = free
        _reviewAccess.value = review
        _isPro.value = paid.value || free || review || aiPaid.value
        _hasAi.value = aiPaid.value || free || review || debugUnlocked
    }

    /** Opens the paid features on this phone only, when [typed] is the reviewers' code. */
    suspend fun enterReviewCode(typed: String): Boolean {
        if (!ReviewCode.opens(typed, Live.current.reviewCode)) {
            // The phone may still have an older live file: read it again before saying no.
            Live.refresh(force = true)
            kotlinx.coroutines.withTimeoutOrNull(8_000) { Live.config.first { ReviewCode.opens(typed, it.reviewCode) } } ?: return false
        }
        aiPrefs.edit().putString("review", ReviewCode.clean(typed)).apply()
        publish()
        return true
    }

    /** [proof] is Google's signed receipt; the chat shows it to Edio's server, which checks it really was bought. */
    private fun setAi(value: Boolean, proof: Purchase? = null) {
        aiPaid.value = value
        aiPrefs.edit().putBoolean("active", value).apply {
            if (!value) { remove("receipt"); remove("signature") }
            else if (proof != null) { putString("receipt", proof.originalJson); putString("signature", proof.signature) }
        }.apply()
        publish()
    }

    private suspend fun connect(): Boolean {
        if (client.isReady) return true
        return suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) cont.resume(false)
                }
            })
        }
    }

    private suspend fun connectAndRefresh() {
        var attempt = 0
        while (!connect()) {
            attempt++
            if (attempt >= 4) {
                _products.value = noPlans("Google Play is not available right now.")
                return
            }
            delay(1500L * attempt)
        }
        refreshPurchases()
        loadProducts()
    }

    /**
     * Called when the app comes back to the front, at most once a minute: a pending payment may have gone
     * through, a subscription may have ended, or Play may have been unreachable at launch.
     */
    fun refreshOnForeground() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastRefresh < 60_000L) return
        lastRefresh = now
        scope.launch {
            if (_products.value.error != null || _products.value.offers.none { it.details != null }) connectAndRefresh()
            else refreshPurchases()
        }
    }

    fun retry() = scope.launch {
        _products.value = PaywallProducts(loading = true)
        connectAndRefresh()
    }

    private suspend fun queryPurchases(type: String): List<Purchase>? = suspendCancellableCoroutine { cont ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
            if (cont.isActive) cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) purchases else null)
        }
    }

    /** Returns true if Pro is active after the refresh, null if Play could not be reached. */
    suspend fun refreshPurchases(): Boolean? {
        if (!connect()) return null
        val subs = queryPurchases(ProductType.SUBS) ?: return null
        val all = subs.filter { PurchaseProof.isGenuine(it.originalJson, it.signature) }
        all.forEach { acknowledge(it) }
        val bought = all.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val ai = bought.any { p -> BillingConfig.AI_ID in p.products }
        val pro = ai || bought.any { p -> BillingConfig.SUBSCRIPTION_ID in p.products }
        proSubToken = subs.firstOrNull { p -> p.purchaseState == Purchase.PurchaseState.PURCHASED && BillingConfig.SUBSCRIPTION_ID in p.products }?.purchaseToken
        setAi(ai, bought.firstOrNull { p -> BillingConfig.AI_ID in p.products })
        setPro(pro || debugUnlocked)
        return pro
    }

    private suspend fun setPro(value: Boolean) {
        paid.value = value
        publish()
        settings.setCachedPro(value) // only what was bought: free access must end when it's switched off
    }

    private fun acknowledge(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || p.isAcknowledged) return
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
    }

    private suspend fun queryDetails(id: String, type: String): List<ProductDetails> = suspendCancellableCoroutine { cont ->
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(type).build()))
            .build()
        client.queryProductDetailsAsync(params) { result, queryResult ->
            val list = if (result.responseCode == BillingClient.BillingResponseCode.OK) queryResult.productDetailsList else emptyList()
            if (cont.isActive) cont.resume(list)
        }
    }

    private suspend fun loadProducts() {
        val subs = queryDetails(BillingConfig.SUBSCRIPTION_ID, ProductType.SUBS).firstOrNull()
        val offers = mutableListOf<PlanOffer>()
        subs?.subscriptionOfferDetails?.let { all ->
            fun pick(basePlan: String): ProductDetails.SubscriptionOfferDetails? {
                val forPlan = all.filter { it.basePlanId == basePlan }
                return forPlan.firstOrNull { o -> o.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L } }
                    ?: forPlan.firstOrNull { it.offerId == null } ?: forPlan.firstOrNull()
            }
            pick(BillingConfig.BASE_PLAN_YEARLY)?.let { o ->
                val phases = o.pricingPhases.pricingPhaseList
                val recurring = phases.lastOrNull() ?: return@let
                val monthly = recurring.priceAmountMicros / 12
                offers += PlanOffer(
                    Plan.YEARLY, recurring.formattedPrice, "per year", trialLabel(phases),
                    formatMicros(monthly, recurring.priceCurrencyCode)?.let { "$it / month" }, subs, o.offerToken,
                )
            }
            pick(BillingConfig.BASE_PLAN_MONTHLY)?.let { o ->
                val phases = o.pricingPhases.pricingPhaseList
                val price = phases.lastOrNull()?.formattedPrice ?: return@let
                offers += PlanOffer(Plan.MONTHLY, price, "per month", trialLabel(phases), null, subs, o.offerToken)
            }
        }
        queryDetails(BillingConfig.AI_ID, ProductType.SUBS).firstOrNull()?.let { ai ->
            val all = ai.subscriptionOfferDetails.orEmpty()
            val o = all.firstOrNull { o -> o.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L } }
                ?: all.firstOrNull { it.offerId == null } ?: all.firstOrNull()
            val phases = o?.pricingPhases?.pricingPhaseList.orEmpty()
            phases.lastOrNull()?.let {
                _aiOffer.value = AiOffer(it.formattedPrice, trialLabel(phases), ai, o?.offerToken)
                if (Live.current.ai.on) offers += PlanOffer(Plan.AI, it.formattedPrice, "per month", trialLabel(phases), null, ai, o?.offerToken)
            }
        }
        _products.value = if (offers.isEmpty()) noPlans("Plans could not be loaded. Check your connection and try again.")
            else PaywallProducts(loading = false, offers = offers.sortedBy { it.plan.ordinal })
    }

    /** Nothing to sell. A test build installed outside Play never has plans, so it shows samples to check the screen with. */
    private fun noPlans(error: String): PaywallProducts {
        if (!BuildConfig.TEST_TOOLS) return PaywallProducts(loading = false, error = error)
        return PaywallProducts(
            loading = false,
            offers = listOfNotNull(
                PlanOffer(Plan.YEARLY, "$14.99", "per year", null, "$1.25 / month", null, null),
                PlanOffer(Plan.MONTHLY, "$1.99", "per month", null, null, null, null),
                if (Live.current.ai.on) PlanOffer(Plan.AI, "$7.99", "per month", "7-day free trial", null, null, null) else null,
            ),
        )
    }

    private fun trialLabel(phases: List<ProductDetails.PricingPhase>): String? {
        val free = phases.firstOrNull { it.priceAmountMicros == 0L } ?: return null
        val m = Regex("P(\\d+)([DWMY])").find(free.billingPeriod) ?: return "Free trial"
        val n = m.groupValues[1].toInt()
        val unit = when (m.groupValues[2]) { "D" -> "day"; "W" -> "week"; "M" -> "month"; else -> "year" }
        return "$n-$unit free trial"
    }

    private fun formatMicros(micros: Long, currency: String): String? = runCatching {
        val f = java.text.NumberFormat.getCurrencyInstance()
        f.currency = java.util.Currency.getInstance(currency)
        f.format(micros / 1_000_000.0)
    }.getOrNull()

    private var lastPlan: String? = null

    fun launchPurchase(activity: Activity, offer: PlanOffer) {
        val details = offer.details ?: return debugUnlock()
        if (offer.plan == Plan.AI) return launchAiPurchase(activity)
        _events.value = null
        lastPlan = offer.plan.name.lowercase()
        val pdp = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
        offer.offerToken?.let { pdp.setOfferToken(it) }
        val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(pdp.build())).build())
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _events.value = PurchaseEvent.Error("Couldn't start the purchase. Please try again.")
        }
    }

    /** Buys the AI plan; an active Pro subscription is swapped for it, with the unused time credited. */
    fun launchAiPurchase(activity: Activity) {
        val offer = _aiOffer.value ?: run {
            _events.value = PurchaseEvent.Error("The AI plan couldn't be loaded. Check your connection and try again.")
            scope.launch { connectAndRefresh() }
            return
        }
        _events.value = null
        lastPlan = "ai"
        val pdp = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(offer.details)
        offer.offerToken?.let { pdp.setOfferToken(it) }
        val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(pdp.build()))
        proSubToken?.let { token ->
            flow.setSubscriptionUpdateParams(
                BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                    .setOldPurchaseToken(token)
                    .setSubscriptionReplacementMode(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION)
                    .build(),
            )
        }
        val result = client.launchBillingFlow(activity, flow.build())
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _events.value = PurchaseEvent.Error("Couldn't start the purchase. Please try again.")
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> scope.launch {
                val purchases = purchases?.filter { PurchaseProof.isGenuine(it.originalJson, it.signature) }
                purchases?.forEach { acknowledge(it) }
                val active = purchases?.any { it.purchaseState == Purchase.PurchaseState.PURCHASED } == true
                if (active) setPro(true)
                // Buying the AI plan next must replace this plan, not add to it.
                purchases?.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED && BillingConfig.SUBSCRIPTION_ID in it.products }?.let { proSubToken = it.purchaseToken }
                if (purchases?.any { it.purchaseState == Purchase.PurchaseState.PURCHASED && BillingConfig.AI_ID in it.products } == true) setAi(true, purchases.first { BillingConfig.AI_ID in it.products })
                com.reelcap.app.analytics.Analytics.event(if (active) "purchase_done" else "purchase_pending", lastPlan)
                _events.value = if (active) PurchaseEvent.Success else PurchaseEvent.Error("Your purchase is pending. Pro unlocks once it completes.")
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch {
                // Already bought: only say so once Google Play confirms it, otherwise nothing would unlock.
                _events.value = if (refreshPurchases() == true) PurchaseEvent.Success
                else PurchaseEvent.Error("Google Play says you already have this plan, but Edio couldn't load it. Check your connection, then tap Restore.")
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                com.reelcap.app.analytics.Analytics.event("purchase_cancel", lastPlan)
                _events.value = PurchaseEvent.Cancelled
            }
            else -> {
                com.reelcap.app.analytics.Analytics.event("purchase_failed", "code ${result.responseCode}")
                _events.value = PurchaseEvent.Error("Purchase failed. Please try again.")
            }
        }
    }

    fun consumeEvent() {
        _events.value = null
    }

    /** Debug and preview builds only: sideloaded APKs can't buy through Play, so allow testing past the paywall. */
    fun debugUnlock() {
        if (!BuildConfig.TEST_TOOLS) return
        debugPrefs.edit().putBoolean("unlocked", true).apply()
        paid.value = true
        publish()
    }
}
