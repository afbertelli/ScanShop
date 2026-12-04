package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.MercadoLivreClient
import com.example.domain.logic.IntentParser
import com.example.domain.model.ProductOffer
import com.example.domain.model.StoreType
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ScanShop", appName)
    }

    @Test
    fun `parse mercado livre poly-card html with href before class`() {
        val client = MercadoLivreClient(
            OkHttpClient(),
            Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build(),
        )
        val sampleHtml = """
            <ol class="ui-search-layout">
              <li class="ui-search-layout__item">
                <div class="poly-card poly-card--list">
                  <img data-src="https://http2.mlstatic.com/D_NQ_NP_123456-MLA.webp" />
                  <h3 class="poly-component__title-wrapper">
                    <a href="https://www.mercadolivre.com.br/notebook-lenovo-ideapad-i5/p/MLB28901234" class="poly-component__title">Notebook Lenovo IdeaPad 1i Intel Core i5 8GB 512GB SSD</a>
                  </h3>
                  <s class="andes-money-amount andes-money-amount--previous">
                    <span class="andes-money-amount__fraction">3.299</span>
                  </s>
                  <div class="poly-price__current">
                    <span class="andes-money-amount__fraction">2.599</span>
                    <span class="andes-money-amount__cents">90</span>
                  </div>
                  <span>Frete grátis</span>
                </div>
              </li>
            </ol>
        """.trimIndent()

        val parsed = client.parseStorefrontHtml(sampleHtml)
        assertEquals(1, parsed.size)
        val offer = parsed.first()
        assertEquals("MLB28901234", offer.externalId)
        assertEquals(2599.90, offer.priceBrl, 0.01)
        assertEquals(3299.0, offer.originalPriceBrl ?: 0.0, 0.01)
        assertTrue(offer.freeShipping)
        assertTrue(offer.affiliateUrl.contains("utm_source=ScanShop"))
    }

    @Test
    fun `intent parser rejects hyphenated laptop motherboard spare part`() {
        val intent = IntentParser.parse("Notebook Lenovo i5")
        val motherboard = ProductOffer(
            id = "ali_99",
            externalId = "99",
            store = StoreType.ALIEXPRESS,
            title = "placa-mae do portatil para Lenovo Ideapad i5",
            priceBrl = 132.59,
            imageUrl = "https://example.com/mb.jpg",
            rawUrl = "https://pt.aliexpress.com/item/99.html",
            affiliateUrl = "https://pt.aliexpress.com/item/99.html",
        )
        assertNull(IntentParser.evaluateAndScore(motherboard, intent, smartFilterEnabled = true))
    }
}
