package com.reelcap.app.data

/**
 * Play Console product IDs. Create these in Play Console → Monetize:
 *  - Subscription "reelcap_pro" with base plans "monthly" and "yearly"
 *    (add a free-trial offer to either base plan and the paywall shows it automatically).
 *  - One-time product "reelcap_lifetime".
 * Prices always come from Play (ProductDetails); nothing is hardcoded.
 */
object BillingConfig {
    const val SUBSCRIPTION_ID = "reelcap_pro"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_YEARLY = "yearly"
    const val LIFETIME_ID = "reelcap_lifetime"
    const val TERMS_URL = "https://play.google.com/about/play-terms/"
    const val SUPPORT_EMAIL = "support@reelcap.app"
}
