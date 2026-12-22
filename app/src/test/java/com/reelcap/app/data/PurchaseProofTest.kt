package com.reelcap.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class PurchaseProofTest {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val public = Base64.getEncoder().encodeToString(keys.public.encoded)
    private val receipt = """{"productId":"edio_ai","purchaseToken":"t"}"""
    private val signature = Signature.getInstance("SHA1withRSA").run {
        initSign(keys.private); update(receipt.toByteArray()); Base64.getEncoder().encodeToString(sign())
    }

    @Test fun onlyReceiptsSignedByTheStoreCount() {
        assertTrue(PurchaseProof.isGenuine(receipt, signature, public))
        assertFalse(PurchaseProof.isGenuine(receipt.replace("edio_ai", "reelcap_pro"), signature, public))
        assertFalse(PurchaseProof.isGenuine(receipt, "", public))
    }

    @Test fun withoutAKeyNobodyLosesWhatTheyPaidFor() {
        assertTrue(PurchaseProof.isGenuine(receipt, "", ""))
        assertTrue(PurchaseProof.isGenuine(receipt, "", "not a key"))
    }
}
