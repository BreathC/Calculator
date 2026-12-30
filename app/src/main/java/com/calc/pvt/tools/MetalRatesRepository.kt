package com.calc.pvt.tools

import android.content.Context
import android.content.SharedPreferences
import com.calc.pvt.converter.CurrencyRateRepository
import com.calc.pvt.core.AppExecutors
import com.calc.pvt.security.InternalVaultCodec
import com.calc.pvt.tools.engine.MetalRatesEngine
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.math.BigDecimal
import java.math.MathContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline-first repository for India Gold (24K/22K/18K) and Silver INR rates.
 * Serves bundled/cached rates immediately and silently updates via [HttpURLConnection] on
 * [AppExecutors.ioExecutor] with 5s timeouts and [AtomicBoolean] cancellation.
 */
class MetalRatesRepository internal constructor(
    private val prefs: SharedPreferences,
    private val currencyRepo: CurrencyRateRepository? = null,
    preloadSync: Boolean = true
) {

    data class MetalSnapshot(
        val gold24kPerGramInr: BigDecimal,
        val silverPerGramInr: BigDecimal,
        val lastUpdatedMillis: Long,
        val isLiveCached: Boolean
    )

    sealed class FetchOutcome {
        data class Updated(val snapshot: MetalSnapshot) : FetchOutcome()
        data class Offline(val snapshot: MetalSnapshot) : FetchOutcome()
    }

    private val lock = Any()
    private var gold24kPerGram: BigDecimal = MetalRatesEngine.DEFAULT_GOLD_24K_PER_GRAM_INR
    private var silverPerGram: BigDecimal = MetalRatesEngine.DEFAULT_SILVER_PER_GRAM_INR
    private var lastUpdatedMillis: Long = 0L
    private var isLiveCached: Boolean = false
    @Volatile
    private var prefsLoaded: Boolean = false

    init {
        if (preloadSync) {
            loadFromPrefs()
        }
    }

    fun prewarm() {
        loadFromPrefs()
    }

    fun getSnapshot(): MetalSnapshot = synchronized(lock) {
        MetalSnapshot(
            gold24kPerGramInr = gold24kPerGram,
            silverPerGramInr = silverPerGram,
            lastUpdatedMillis = lastUpdatedMillis,
            isLiveCached = isLiveCached
        )
    }

    fun fetchLatestRatesAsync(
        cancelFlag: AtomicBoolean,
        onComplete: (FetchOutcome) -> Unit
    ) {
        AppExecutors.runIo {
            val outcome = fetchLatestRatesBlocking(cancelFlag)
            if (!cancelFlag.get()) {
                AppExecutors.postMain {
                    if (!cancelFlag.get()) {
                        onComplete(outcome)
                    }
                }
            }
        }
    }

    internal fun fetchLatestRatesBlocking(
        cancelFlag: AtomicBoolean,
        fetcher: () -> Pair<BigDecimal, BigDecimal>? = { fetchSpotInrPerGram(cancelFlag) }
    ): FetchOutcome {
        if (cancelFlag.get()) return FetchOutcome.Offline(getSnapshot())

        val fetched = try {
            fetcher()
        } catch (_: Exception) {
            null
        }

        if (cancelFlag.get() || fetched == null) {
            return FetchOutcome.Offline(getSnapshot())
        }

        val (goldInr, silverInr) = fetched
        if (goldInr.signum() <= 0 || silverInr.signum() <= 0) {
            return FetchOutcome.Offline(getSnapshot())
        }

        val now = System.currentTimeMillis()
        synchronized(lock) {
            gold24kPerGram = goldInr
            silverPerGram = silverInr
            lastUpdatedMillis = now
            isLiveCached = true
            prefs.edit()
                .putString(KEY_GOLD_PER_GRAM, goldInr.toPlainString())
                .putString(KEY_SILVER_PER_GRAM, silverInr.toPlainString())
                .putLong(KEY_UPDATED_MS, now)
                .apply()
        }
        return FetchOutcome.Updated(getSnapshot())
    }

    private fun fetchSpotInrPerGram(cancelFlag: AtomicBoolean): Pair<BigDecimal, BigDecimal>? {
        val usdToInr = currencyRepo?.getSnapshot()?.ratesUsd?.get("INR")
            ?: BigDecimal("85.40")
        val xauUsd = fetchSpotPriceUsd(InternalVaultCodec.metalXauUrl(), cancelFlag) ?: return null
        if (cancelFlag.get()) return null
        val xagUsd = fetchSpotPriceUsd(InternalVaultCodec.metalXagUrl(), cancelFlag) ?: return null
        if (cancelFlag.get()) return null

        val goldInrGram = xauUsd.multiply(usdToInr, MathContext.DECIMAL128)
            .divide(GRAMS_PER_TROY_OZ, MathContext.DECIMAL128)
        val silverInrGram = xagUsd.multiply(usdToInr, MathContext.DECIMAL128)
            .divide(GRAMS_PER_TROY_OZ, MathContext.DECIMAL128)

        return goldInrGram to silverInrGram
    }

    private fun fetchSpotPriceUsd(endpoint: String, cancelFlag: AtomicBoolean): BigDecimal? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            if (cancelFlag.get() || connection.responseCode != HttpURLConnection.HTTP_OK) return null

            val body = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { r ->
                r.readText()
            }
            val priceStr = JSONObject(body).optString("price", "")
            val price = priceStr.toBigDecimalOrNull()
            if (price != null && price.signum() > 0) price else null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun loadFromPrefs() {
        if (prefsLoaded) return
        val goldStr = prefs.getString(KEY_GOLD_PER_GRAM, null)
        val silverStr = prefs.getString(KEY_SILVER_PER_GRAM, null)
        val ts = prefs.getLong(KEY_UPDATED_MS, 0L)

        val g = goldStr?.toBigDecimalOrNull()
        val s = silverStr?.toBigDecimalOrNull()
        synchronized(lock) {
            if (!isLiveCached && g != null && g.signum() > 0 && s != null && s.signum() > 0) {
                gold24kPerGram = g
                silverPerGram = s
                lastUpdatedMillis = ts
                isLiveCached = ts > 0L
            }
            prefsLoaded = true
        }
    }

    companion object {
        private const val PREFS_NAME = "calculator_metal_rates_prefs"
        private const val KEY_GOLD_PER_GRAM = "gold_24k_inr_gram"
        private const val KEY_SILVER_PER_GRAM = "silver_inr_gram"
        private const val KEY_UPDATED_MS = "metal_updated_ms"

        private const val TIMEOUT_MS = 5000
        private val GRAMS_PER_TROY_OZ = BigDecimal("31.1034768")

        @Volatile
        private var instance: MetalRatesRepository? = null

        fun getInstance(context: Context): MetalRatesRepository {
            return instance ?: synchronized(this) {
                val appCtx = context.applicationContext
                instance ?: MetalRatesRepository(
                    prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                    currencyRepo = CurrencyRateRepository.getInstance(appCtx),
                    preloadSync = false
                ).also { repo ->
                    instance = repo
                    AppExecutors.runIo { repo.prewarm() }
                }
            }
        }
    }
}
