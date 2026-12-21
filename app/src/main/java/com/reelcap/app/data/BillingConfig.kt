package com.reelcap.app.data

/**
 * Play Console product IDs. Create these in Play Console → Monetize:
 *  - Subscription "reelcap_pro" with base plans "monthly" and "yearly"
 *    (add a free-trial offer to either base plan and the paywall shows it automatically).
 *  - Subscription "edio_ai" with one base plan "monthly": Pro plus the AI chat.
 * Prices always come from Play (ProductDetails); nothing is hardcoded.
 */
object BillingConfig {
    const val SUBSCRIPTION_ID = "reelcap_pro"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_YEARLY = "yearly"
    /** The AI plan: everything in Pro plus the chat that edits by request. One monthly base plan. */
    const val AI_ID = "edio_ai"
    /** Public copies of the in-app policy and terms (dashboard/app/legal), for the Play listing. */
    const val PRIVACY_URL = "https://reel-cap-dashboard.vercel.app/privacy"
    const val TERMS_URL = "https://reel-cap-dashboard.vercel.app/terms"
    const val SUPPORT_EMAIL = "rayanshahid98@gmail.com"
}
