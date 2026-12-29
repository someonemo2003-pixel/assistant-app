package com.myassistant.app.admin

import com.myassistant.app.admin.StoreRules.Pick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreRulesTest {
    private val page = "com.google.android.finsky.activities.MainActivity"
    private fun leaves(locked: Boolean = true, cls: String? = page, byHand: Boolean = true, until: Long = 0, now: Long = 100) =
        StoreRules.mustLeave(locked, cls, byHand, until, now)

    @Test fun closesOnlyAStoreOpenedByHand() {
        assertTrue(leaves())
        assertTrue(leaves(cls = "com.android.vending.AssetBrowserActivity"))
        assertFalse(leaves(locked = false))
        assertFalse(leaves(until = 200))
        assertTrue(leaves(until = 100))
    }

    @Test fun neverGetsInTheWayOfPaying() {
        // Sent to the store by any app, or it isn't known by what: the store stays.
        assertFalse(leaves(byHand = false))
        // Play's small windows over an app: paying, in-app update, anything not known.
        assertFalse(leaves(cls = "com.google.android.finsky.billing.acquire.LockToPortraitUiBuilderHostActivity"))
        assertFalse(leaves(cls = "android.widget.FrameLayout"))
        assertFalse(leaves(cls = null))
    }

    /** Only the store lock knows RedotPay: the bank pause is as it was. */
    @Test fun bankPauseIsUnchanged() = assertFalse(BankPause.isBank("com.redotpay"))

    /** A 1080 x 2400 screen with the publisher's name ending at 500. */
    @Test fun pressesOnlyTheAppsOwnButton() {
        assertTrue(StoreRules.isOwnButton(500, 760, 2400))
        assertFalse(StoreRules.isOwnButton(500, 300, 2400))
        assertFalse(StoreRules.isOwnButton(500, 1500, 2400))
        assertTrue(StoreRules.isMainButton(980, 1080))
        assertFalse(StoreRules.isMainButton(220, 1080))
        assertTrue(listOf("Ad", "إعلان", "Sponsored · Suggested for you").all(StoreRules::isAdLabel))
        assertFalse(listOf("Contains ads", "يحتوي على إعلانات", "Adobe").any(StoreRules::isAdLabel))
    }

    private val redot = StoreApp("com.redotpay", "RedotPay: Crypto Card & Pay", "Red Dot Technology Limited")
    private val whats = StoreApp("com.whatsapp", "WhatsApp Messenger", "WhatsApp LLC")
    private val calc1 = StoreApp("com.google.android.calculator", "الآلة الحاسبة", "Google LLC")
    private val calc2 = StoreApp("apps.r.calculator", "الآلة الحاسبة", "Prometheus Interactive LLC")

    @Test fun neverWaitsLongInTheStore() {
        assertFalse(StoreRules.outOfTime(openedAt = 1_000, pressedAt = 0, now = 20_999))
        assertTrue(StoreRules.outOfTime(openedAt = 1_000, pressedAt = 0, now = 21_000))
        // The press starts its own short wait, however late it came.
        assertFalse(StoreRules.outOfTime(openedAt = 1_000, pressedAt = 20_900, now = 24_800))
        assertTrue(StoreRules.outOfTime(openedAt = 1_000, pressedAt = 2_000, now = 6_000))
        assertTrue(StoreRules.leavesAfter(pressed = true, locked = false))
        assertTrue(StoreRules.leavesAfter(pressed = false, locked = true))
        assertFalse(StoreRules.leavesAfter(pressed = false, locked = false))
    }

    @Test fun leavesAndCoversOnlyThePageItKnows() {
        assertTrue(StoreRules.mayReturn(StoreRules.PLAY, ownPage = true))
        assertFalse(StoreRules.mayReturn(StoreRules.PLAY, ownPage = false)) // a question or a payment in the store
        for (front in listOf("com.redotpay", "com.egyptianbanks.instapay", "com.whatsapp", null)) {
            assertFalse(StoreRules.mayReturn(front, ownPage = true))
            assertFalse(StoreRules.mayCover(front, ownPage = true, calling = false))
        }
        assertTrue(StoreRules.mayCover(StoreRules.PLAY, ownPage = true, calling = false))
        assertFalse(StoreRules.mayCover(StoreRules.PLAY, ownPage = true, calling = true))
    }

    @Test fun picksAloneOnlyWithoutDoubt() {
        assertEquals(Pick.One(redot), StoreRules.pick("redotpay", listOf(redot, whats)))
        assertEquals(Pick.Ask(listOf(calc1, calc2)), StoreRules.pick("الاله الحاسبه", listOf(calc1, calc2)))
        // The right name, but something else (an advert) came first.
        assertEquals(Pick.Ask(listOf(redot, whats)), StoreRules.pick("RedotPay", listOf(whats, redot)))
        assertEquals(Pick.Ask(listOf(redot)), StoreRules.pick("redot", listOf(redot)))
        assertEquals(Pick.None, StoreRules.pick("x", emptyList()))
        assertEquals(4, (StoreRules.pick("zzz", (1..9).map { StoreApp("a.b$it", "App $it", "P") }) as Pick.Ask).apps.size)
    }

    @Test fun readsPackagesAndLinks() {
        assertEquals("com.whatsapp", StoreRules.packageIn("com.whatsapp"))
        assertEquals("com.whatsapp", StoreRules.packageIn("شوف https://play.google.com/store/apps/details?hl=ar&id=com.whatsapp&gl=EG"))
        assertNull(StoreRules.packageIn("واتساب"))
        assertNull(StoreRules.packageIn("angry birds 2"))
    }

    @Test fun readsTheSearchPage() {
        val html = """
            <a href="/store/apps/details?id=com.redotpay" aria-label="RedotPay" class="Q"></a><div><img src="x" alt="Icon image" />
            <div class="v">RedotPay: Crypto Card &amp; Pay</div><div class="L">Red Dot Technology Limited</div><span>4.6</span></div>
            <a class="S" href="/store/apps/details?id=com.google.android.calculator" jslog="1"><div><img src="y" /></div>
            <span class="D">الآلة الحاسبة</span><span class="w">Google  LLC</span><i>star</i></a>
            <a href="/store/apps/details?id=com.google.android.calculator">again</a>
            <a href="/store/apps/details?id=broken.card"><img src="z" /></a>
        """.trimIndent()
        assertEquals(listOf(redot, calc1), StoreRules.parseSearch(html))
        assertTrue(StoreRules.parseSearch("<html></html>").isEmpty())
    }
}
