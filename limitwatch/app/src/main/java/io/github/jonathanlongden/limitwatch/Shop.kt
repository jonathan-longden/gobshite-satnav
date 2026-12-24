package io.github.jonathanlongden.limitwatch

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The one-off "Limit Watch Pro" unlock, sold through Google Play.
 *
 * SHOP_LIVE is the only switch. While false (closed testing) everyone gets Pro free and
 * no prices are shown. At launch: create the product "pro_unlock" in Play Console,
 * set SHOP_LIVE = true and rebuild. Card details never reach this app; Google handles them.
 */
class Shop(context: Context) {
    data class State(val pro: Boolean, val price: String? = null, val message: String? = null)

    private val prefs = context.getSharedPreferences("shop", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(State(pro = !SHOP_LIVE || prefs.getBoolean("pro", false)))
    val state: StateFlow<State> = _state
    private var details: ProductDetails? = null

    private val client = BillingClient.newBuilder(context)
        .setListener { result, purchases -> handle(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    init { if (SHOP_LIVE) connect() }

    private fun connect() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode != BillingClient.BillingResponseCode.OK) return
                queryProduct(); restore(quiet = true)
            }
            override fun onBillingServiceDisconnected() {}
        })
    }

    private fun queryProduct() {
        val q = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT).setProductType(BillingClient.ProductType.INAPP).build()
        )).build()
        client.queryProductDetailsAsync(q) { _, result ->
            details = result.productDetailsList.firstOrNull()
            _state.value = _state.value.copy(price = details?.oneTimePurchaseOfferDetails?.formattedPrice)
        }
    }

    fun restore(quiet: Boolean = false) {
        if (!SHOP_LIVE) return
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { _, purchases ->
            val owned = purchases.any { PRODUCT in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
            purchases.forEach { acknowledge(it) }
            if (owned) setPro(true)
            if (!quiet) _state.value = _state.value.copy(message = if (owned) "Pro restored." else "No purchase found on this Google account.")
        }
    }

    fun buy(activity: Activity) {
        val d = details ?: run { _state.value = _state.value.copy(message = "The shop isn't available right now."); return }
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()
        )).build()
        client.launchBillingFlow(activity, params)
    }

    private fun handle(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases?.forEach { p ->
                when (p.purchaseState) {
                    Purchase.PurchaseState.PURCHASED -> { acknowledge(p); setPro(true); _state.value = _state.value.copy(message = "Thank you. Pro is unlocked.") }
                    Purchase.PurchaseState.PENDING -> _state.value = _state.value.copy(message = "Payment pending. Pro unlocks when Google confirms it.")
                    else -> {}
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> { setPro(true); restore(quiet = true) }
            BillingClient.BillingResponseCode.USER_CANCELED -> {}
            else -> _state.value = _state.value.copy(message = "Purchase didn't go through. You have not been charged.")
        }
    }

    private fun acknowledge(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || p.isAcknowledged) return
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {}
    }

    private fun setPro(v: Boolean) {
        prefs.edit().putBoolean("pro", v).apply()
        _state.value = _state.value.copy(pro = v || !SHOP_LIVE)
    }

    fun clearMessage() { _state.value = _state.value.copy(message = null) }

    companion object {
        const val SHOP_LIVE = false
        const val PRODUCT = "pro_unlock"
    }
}

/** User settings, stored on the phone. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var voice: Boolean get() = p.getBoolean("voice", true); set(v) = p.edit().putBoolean("voice", v).apply()
    var beeps: Boolean get() = p.getBoolean("beeps", true); set(v) = p.edit().putBoolean("beeps", v).apply()
    var cameras: Boolean get() = p.getBoolean("cameras", true); set(v) = p.edit().putBoolean("cameras", v).apply()
    /** Warn when this many mph over the limit (0 = at the limit). */
    var tolerance: Int get() = p.getInt("tolerance", 2); set(v) = p.edit().putInt("tolerance", v).apply()
    /** Car speedos read high by law; add this % so the app matches the dashboard. */
    var speedoBoost: Int get() = p.getInt("speedo", 0); set(v) = p.edit().putInt("speedo", v).apply()
    /** Pro: read speed limit signs through the rear camera (phone in a windscreen holder). */
    var signCamera: Boolean get() = p.getBoolean("signcam", false); set(v) = p.edit().putBoolean("signcam", v).apply()
    var keepScreenOn: Boolean get() = p.getBoolean("screen", true); set(v) = p.edit().putBoolean("screen", v).apply()
    var acceptedNotice: Boolean get() = p.getBoolean("notice", false); set(v) = p.edit().putBoolean("notice", v).apply()
}
