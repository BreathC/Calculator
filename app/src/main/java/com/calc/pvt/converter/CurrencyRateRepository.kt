package com.calc.pvt.converter

import android.content.Context
import android.content.SharedPreferences
import com.calc.pvt.core.AppExecutors
import com.calc.pvt.security.InternalVaultCodec
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline-first Currency FX repository.
 * Ships bundled baseline rates for instant zero-delay startup, serves cached rates immediately,
 * and silently refreshes live USD-based rates via [HttpURLConnection] on [AppExecutors.networkExecutor].
 */
class CurrencyRateRepository internal constructor(
    private val prefs: SharedPreferences,
    private val codec: RatesCodec = OrgJsonRatesCodec,
    preloadSync: Boolean = true
) {

    data class CurrencySnapshot(
        val ratesUsd: Map<String, BigDecimal>,
        val lastUpdatedMillis: Long,
        val isLiveCached: Boolean
    )

    sealed class FetchOutcome {
        data class Updated(val snapshot: CurrencySnapshot) : FetchOutcome()
        data class Offline(val snapshot: CurrencySnapshot) : FetchOutcome()
    }

    private val lock = Any()
    private var cachedRates: Map<String, BigDecimal> = UnitConversionEngine.DEFAULT_CURRENCY_RATES_USD
    private var lastUpdatedMillis: Long = 0L
    private var hasCachedLiveRates: Boolean = false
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

    fun getSnapshot(): CurrencySnapshot = synchronized(lock) {
        CurrencySnapshot(
            ratesUsd = cachedRates,
            lastUpdatedMillis = lastUpdatedMillis,
            isLiveCached = hasCachedLiveRates
        )
    }

    fun fetchLatestRatesAsync(
        cancelFlag: AtomicBoolean,
        onComplete: (FetchOutcome) -> Unit
    ) {
        AppExecutors.runNetwork {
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
        fetcher: () -> String? = { downloadRatesJson(cancelFlag) }
    ): FetchOutcome {
        if (cancelFlag.get()) return FetchOutcome.Offline(getSnapshot())

        val rawJson = try {
            fetcher()
        } catch (_: Exception) {
            null
        }

        if (cancelFlag.get() || rawJson.isNullOrBlank()) {
            return FetchOutcome.Offline(getSnapshot())
        }

        val parsed = codec.decodeRates(rawJson)
        if (parsed.isEmpty()) {
            return FetchOutcome.Offline(getSnapshot())
        }

        val merged = LinkedHashMap(UnitConversionEngine.DEFAULT_CURRENCY_RATES_USD)
        for ((code, rate) in parsed) {
            if (rate.signum() > 0) {
                merged[code] = rate
            }
        }
        merged["USD"] = BigDecimal.ONE

        val now = System.currentTimeMillis()
        synchronized(lock) {
            cachedRates = merged
            lastUpdatedMillis = now
            hasCachedLiveRates = true
            prefs.edit()
                .putString(KEY_RATES_JSON, codec.encodeRates(merged))
                .putLong(KEY_LAST_UPDATED_MS, now)
                .apply()
        }

        return FetchOutcome.Updated(getSnapshot())
    }

    private fun downloadRatesJson(cancelFlag: AtomicBoolean): String? {
        return fetchEndpoint(InternalVaultCodec.fxPrimaryUrl(), cancelFlag)
            ?: fetchEndpoint(InternalVaultCodec.fxFallbackUrl(), cancelFlag)
    }

    private fun fetchEndpoint(endpoint: String, cancelFlag: AtomicBoolean): String? {
        if (cancelFlag.get()) return null
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            if (cancelFlag.get()) return null
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null

            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder(4096)
                var line = reader.readLine()
                while (line != null) {
                    if (cancelFlag.get()) return null
                    sb.append(line)
                    line = reader.readLine()
                }
                sb.toString()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun loadFromPrefs() {
        if (prefsLoaded) return
        val json = prefs.getString(KEY_RATES_JSON, null)
        val savedTs = prefs.getLong(KEY_LAST_UPDATED_MS, 0L)
        if (json == null) {
            prefsLoaded = true
            return
        }
        val decoded = codec.decodeRates(json)
        if (decoded.isEmpty()) {
            prefsLoaded = true
            return
        }

        val merged = LinkedHashMap(UnitConversionEngine.DEFAULT_CURRENCY_RATES_USD)
        for ((code, rate) in decoded) {
            if (rate.signum() > 0) {
                merged[code] = rate
            }
        }
        merged["USD"] = BigDecimal.ONE

        synchronized(lock) {
            if (!hasCachedLiveRates) {
                cachedRates = merged
                lastUpdatedMillis = savedTs
                hasCachedLiveRates = savedTs > 0L
            }
            prefsLoaded = true
        }
    }

    internal interface RatesCodec {
        fun encodeRates(rates: Map<String, BigDecimal>): String
        fun decodeRates(rawJson: String): Map<String, BigDecimal>
    }

    internal object OrgJsonRatesCodec : RatesCodec {
        override fun encodeRates(rates: Map<String, BigDecimal>): String {
            val obj = JSONObject()
            for ((code, rate) in rates) {
                obj.put(code, rate.toPlainString())
            }
            return JSONObject().apply { put("rates", obj) }.toString()
        }

        override fun decodeRates(rawJson: String): Map<String, BigDecimal> {
            return try {
                val root = JSONObject(rawJson)
                val ratesObj = root.optJSONObject("rates") ?: root
                val out = LinkedHashMap<String, BigDecimal>()
                val keys = ratesObj.keys()
                while (keys.hasNext()) {
                    val code = keys.next()
                    val numStr = ratesObj.optString(code, "")
                    val bd = try {
                        BigDecimal(numStr)
                    } catch (_: NumberFormatException) {
                        null
                    }
                    if (bd != null && bd.signum() > 0) {
                        out[code] = bd
                    }
                }
                out
            } catch (_: Exception) {
                emptyMap()
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "calculator_fx_rates_prefs"
        private const val KEY_RATES_JSON = "cached_rates_json"
        private const val KEY_LAST_UPDATED_MS = "last_updated_ms"
        private const val TIMEOUT_MS = 5000

        @Volatile
        private var instance: CurrencyRateRepository? = null

        fun getInstance(context: Context): CurrencyRateRepository {
            return instance ?: synchronized(this) {
                instance ?: CurrencyRateRepository(
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                    preloadSync = false
                ).also { repo ->
                    instance = repo
                    AppExecutors.runIo { repo.prewarm() }
                }
            }
        }
    }
}
