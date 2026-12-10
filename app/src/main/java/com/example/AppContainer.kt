package com.example

import android.content.Context
import com.example.data.local.ScanShopDatabase
import com.example.data.remote.AliExpressAffiliateClient
import com.example.data.remote.MercadoLivreClient
import com.example.data.remote.ShopeeAffiliateClient
import com.example.data.repository.FavoritesRepository
import com.example.data.repository.StoreRepository
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host
        val bucket = store.getOrPut(host) { mutableListOf() }
        synchronized(bucket) {
            cookies.forEach { incoming ->
                bucket.removeAll { it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path }
                if (incoming.expiresAt > System.currentTimeMillis()) {
                    bucket.add(incoming)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val matching = mutableListOf<Cookie>()
        store.values.forEach { bucket ->
            synchronized(bucket) {
                bucket.removeAll { it.expiresAt <= now }
                bucket.forEach { cookie ->
                    if (cookie.matches(url)) matching.add(cookie)
                }
            }
        }
        return matching
    }
}

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    // Shared OkHttpClient with connection pooling, disk HTTP cache, and zero credential logging
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(InMemoryCookieJar())
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .cache(Cache(File(appContext.cacheDir, "scanshop_http_cache"), 15L * 1024L * 1024L))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val database: ScanShopDatabase by lazy {
        ScanShopDatabase.getInstance(appContext)
    }

    private val mercadoLivreClient: MercadoLivreClient by lazy {
        MercadoLivreClient(httpClient, moshi)
    }

    private val shopeeClient: ShopeeAffiliateClient by lazy {
        ShopeeAffiliateClient(httpClient, moshi)
    }

    private val aliExpressClient: AliExpressAffiliateClient by lazy {
        AliExpressAffiliateClient(httpClient)
    }

    val storeRepository: StoreRepository by lazy {
        StoreRepository(
            mercadoLivreClient = mercadoLivreClient,
            shopeeClient = shopeeClient,
            aliExpressClient = aliExpressClient,
        )
    }

    val favoritesRepository: FavoritesRepository by lazy {
        FavoritesRepository(
            favoriteDao = database.favoriteDao(),
            storeRepository = storeRepository,
        )
    }

    val recentSearchStore: com.example.data.local.RecentSearchStore by lazy {
        com.example.data.local.RecentSearchStore(appContext)
    }

    val termsPreferencesStore: com.example.data.local.TermsPreferencesStore by lazy {
        com.example.data.local.TermsPreferencesStore(appContext)
    }
}
