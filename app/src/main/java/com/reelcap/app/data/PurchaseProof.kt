package com.reelcap.app.data

import com.reelcap.app.BuildConfig
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Checks Google Play's signature on a purchase, so an app that only pretends to be the store can't
 * hand out Pro. Uses the app's licensing key (Play Console → Monetise with Play → Monetisation setup),
 * which is public; until it is set (playLicenseKey in gradle.properties) every purchase counts.
 */
object PurchaseProof {
    fun isGenuine(receipt: String, signature: String, key: String = BuildConfig.PLAY_LICENSE_KEY): Boolean {
        if (key.isBlank()) return true
        // A key that can't be read is our mistake, not the buyer's: don't take away what they paid for.
        val public = runCatching { KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(key.trim()))) }.getOrNull() ?: return true
        return runCatching {
            Signature.getInstance("SHA1withRSA").run {
                initVerify(public)
                update(receipt.toByteArray())
                verify(Base64.getDecoder().decode(signature))
            }
        }.getOrDefault(false)
    }
}
