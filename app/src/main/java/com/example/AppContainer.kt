package com.example

import android.content.Context
import com.example.data.local.ScanShopDatabase
import com.example.data.remote.AliExpressAffiliateClient
import com.example.data.remote.MercadoLivreAuthManager
import com.example.data.remote.MercadoLivreClient
import com.example.data.remote.ShopeeAffiliateClient
import com.example.data.repository.FavoritesRepository
import com.example.data.repository.StoreRepository
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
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

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    // Secure OkHttpClient: no body/header logging to guarantee credentials & signatures are never leaked to logs
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(InMemoryCookieJar())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val database: ScanShopDatabase = ScanShopDatabase.getInstance(context)

    val mercadoLivreAuthManager: MercadoLivreAuthManager = MercadoLivreAuthManager(context, httpClient)

    private val mercadoLivreClient = MercadoLivreClient(httpClient, moshi, mercadoLivreAuthManager)
    private val shopeeClient = ShopeeAffiliateClient(httpClient, moshi)
    private val aliExpressClient = AliExpressAffiliateClient(httpClient)

    val storeRepository: StoreRepository = StoreRepository(
        mercadoLivreClient = mercadoLivreClient,
        shopeeClient = shopeeClient,
        aliExpressClient = aliExpressClient,
    )

    val favoritesRepository: FavoritesRepository = FavoritesRepository(
        favoriteDao = database.favoriteDao(),
        storeRepository = storeRepository,
    )
}
