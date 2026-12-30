package com.wordsnap.app.billing

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.wordsnap.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// 完整版：Google Play 一次性購買（商品 ID full_version）
// 免費版：只能玩男勇者、女魔法師、貓族；道具屋買不到技能道具；只有一本冒險日誌（字數不限）；不會出現大魔王
// 買過就記在手機裡（離線也算數），每次打開 App 再跟 Play 確認一次；換手機按「恢復購買」
object FullVersion {
    // Play 管理中心「應用程式內產品」要建立同一個 ID
    const val PRODUCT_ID = "full_version"

    private const val PREFS = "full_version"
    private const val KEY_OWNED = "owned"
    private const val KEY_TEST = "test_unlocked"

    // 購買或恢復的結果，顯示在解鎖視窗裡
    enum class Status { Working, Purchased, Restored, NotFound, Pending, Unavailable, Error }

    private val owned = MutableStateFlow(false)
    private val testUnlocked = MutableStateFlow(false)
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    // Play 上的價格（例如 NT$90），還沒查到是 null
    private val _price = MutableStateFlow<String?>(null)
    val price: StateFlow<String?> = _price.asStateFlow()

    private val _status = MutableStateFlow<Status?>(null)
    val status: StateFlow<Status?> = _status.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var client: BillingClient? = null
    private var details: ProductDetails? = null
    private var connecting = false
    private val waiting = mutableListOf<(Boolean) -> Unit>()

    // 測試版（按 ▶ 的除錯版、releaseTest）可以在遊戲設定切換「假裝已買完整版」
    val canTest: Boolean get() = BuildConfig.TEST_SAVES

    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        owned.value = p.getBoolean(KEY_OWNED, false)
        testUnlocked.value = canTest && p.getBoolean(KEY_TEST, false)
        updateUnlocked()
        client = runCatching {
            BillingClient.newBuilder(app)
                .setListener { result, purchases -> onPurchasesUpdated(result, purchases) }
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .build()
        }.getOrNull()
        refresh()
    }

    fun isTestUnlocked(): Boolean = testUnlocked.value

    fun setTestUnlocked(on: Boolean) {
        if (!canTest) return
        testUnlocked.value = on
        prefs?.edit()?.putBoolean(KEY_TEST, on)?.apply()
        updateUnlocked()
    }

    fun clearStatus() {
        _status.value = null
    }

    // 打開 App、回到 App 時悄悄跟 Play 確認買過沒有（順便查價格）
    fun refresh() {
        connect { ok ->
            if (ok) {
                queryPurchases(userAsked = false)
                if (details == null) queryDetails { }
            }
        }
    }

    // 「恢復購買」：換手機或重裝後，用同一個 Google 帳號找回完整版
    fun restore() {
        _status.value = Status.Working
        connect { ok ->
            if (ok) queryPurchases(userAsked = true) else _status.value = Status.Unavailable
        }
    }

    // 「購買完整版」：打開 Play 的付款畫面
    fun buy(activity: Activity) {
        _status.value = Status.Working
        connect { ok ->
            if (!ok) {
                _status.value = Status.Unavailable
                return@connect
            }
            queryDetails { product ->
                val c = client
                if (product == null || c == null) {
                    _status.value = Status.Unavailable
                    return@queryDetails
                }
                val params = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(
                        listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product).build()),
                    )
                    .build()
                val result = runCatching { c.launchBillingFlow(activity, params) }.getOrNull()
                when (result?.responseCode) {
                    BillingResponseCode.OK -> Unit // 結果會從 onPurchasesUpdated 回來
                    BillingResponseCode.ITEM_ALREADY_OWNED -> queryPurchases(userAsked = true)
                    else -> _status.value = Status.Error
                }
            }
        }
    }

    private fun updateUnlocked() {
        _unlocked.value = owned.value || testUnlocked.value
    }

    private fun setOwned(value: Boolean) {
        owned.value = value
        prefs?.edit()?.putBoolean(KEY_OWNED, value)?.apply()
        updateUnlocked()
    }

    // 連上 Play 帳單服務；已經連著就直接做，連不上回傳 false
    private fun connect(then: (Boolean) -> Unit) {
        val c = client ?: return then(false)
        if (c.isReady) return then(true)
        waiting += then
        if (connecting) return
        connecting = true
        val started = runCatching {
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    finishConnect(result.responseCode == BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    // 下次要用時會再連一次
                    finishConnect(false)
                }
            })
        }.isSuccess
        if (!started) finishConnect(false)
    }

    private fun finishConnect(ok: Boolean) {
        connecting = false
        val callbacks = waiting.toList()
        waiting.clear()
        callbacks.forEach { it(ok) }
    }

    private fun queryDetails(then: (ProductDetails?) -> Unit) {
        details?.let { return then(it) }
        val c = client ?: return then(null)
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        val started = runCatching {
            c.queryProductDetailsAsync(params) { result, detailsResult ->
                val product = if (result.responseCode == BillingResponseCode.OK) {
                    detailsResult.productDetailsList.firstOrNull { it.productId == PRODUCT_ID }
                } else {
                    null
                }
                if (product != null) {
                    details = product
                    @Suppress("DEPRECATION")
                    _price.value = product.oneTimePurchaseOfferDetails?.formattedPrice
                }
                then(product)
            }
        }.isSuccess
        if (!started) then(null)
    }

    private fun queryPurchases(userAsked: Boolean) {
        val c = client ?: return
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        val started = runCatching {
            c.queryPurchasesAsync(params) { result, purchases ->
                if (result.responseCode != BillingResponseCode.OK) {
                    if (userAsked) _status.value = Status.Error
                    return@queryPurchasesAsync
                }
                val mine = purchases.filter { PRODUCT_ID in it.products }
                val bought = mine.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                bought.forEach(::acknowledge)
                // 只有 Play 明確回答時才更新（退款後會變回免費版）
                setOwned(bought.isNotEmpty())
                if (userAsked) {
                    _status.value = when {
                        bought.isNotEmpty() -> Status.Restored
                        mine.any { it.purchaseState == Purchase.PurchaseState.PENDING } -> Status.Pending
                        else -> Status.NotFound
                    }
                }
            }
        }.isSuccess
        if (!started && userAsked) _status.value = Status.Error
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> {
                val mine = purchases.orEmpty().filter { PRODUCT_ID in it.products }
                val bought = mine.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                if (bought.isNotEmpty()) {
                    bought.forEach(::acknowledge)
                    setOwned(true)
                    _status.value = Status.Purchased
                } else if (mine.any { it.purchaseState == Purchase.PurchaseState.PENDING }) {
                    _status.value = Status.Pending
                } else {
                    _status.value = null
                }
            }
            BillingResponseCode.USER_CANCELED -> _status.value = null
            BillingResponseCode.ITEM_ALREADY_OWNED -> queryPurchases(userAsked = true)
            else -> _status.value = Status.Error
        }
    }

    // 買到的東西要在 3 天內確認，不然 Play 會自動退款
    private fun acknowledge(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        val c = client ?: return
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        runCatching { c.acknowledgePurchase(params) { } }
    }
}
