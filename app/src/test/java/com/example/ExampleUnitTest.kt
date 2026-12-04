package com.example

import com.example.data.remote.SignatureUtils
import com.example.domain.logic.CurrencyFormatter
import com.example.domain.logic.IntentParser
import com.example.domain.model.MatchLevel
import com.example.domain.model.ProductOffer
import com.example.domain.model.StoreType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `intent parser detects brand category and filters accessories`() {
        val intent = IntentParser.parse("iPhone 15 128GB")
        assertEquals("Apple", intent.detectedBrand)
        assertEquals("Smartphones", intent.detectedCategory)

        val phoneOffer = ProductOffer(
            id = "ml_1",
            externalId = "1",
            store = StoreType.MERCADO_LIVRE,
            title = "Apple iPhone 15 128GB Preto Tela 6.1",
            priceBrl = 4399.0,
            imageUrl = "https://example.com/1.jpg",
            rawUrl = "https://www.mercadolivre.com.br/p/MLB1",
            affiliateUrl = "https://www.mercadolivre.com.br/p/MLB1",
            freeShipping = true,
        )
        val caseOffer = phoneOffer.copy(
            id = "ml_2",
            title = "Capinha Silicone MagSafe para iPhone 15 128GB",
            priceBrl = 49.90,
        )

        val penDriveOffer = phoneOffer.copy(
            id = "ali_3",
            store = StoreType.ALIEXPRESS,
            title = "Pen Drive Dual Metálico Lexar USB 3.2 e Type-C D400 128GB",
            priceBrl = 79.99,
        )

        val evaluatedPhone = IntentParser.evaluateAndScore(phoneOffer, intent, smartFilterEnabled = true)
        val evaluatedCase = IntentParser.evaluateAndScore(caseOffer, intent, smartFilterEnabled = true)
        val evaluatedPenDrive = IntentParser.evaluateAndScore(penDriveOffer, intent, smartFilterEnabled = true)

        assertNotNull(evaluatedPhone)
        assertEquals(MatchLevel.HIGH, evaluatedPhone?.matchLevel)
        assertNull(evaluatedCase)
        assertNull(evaluatedPenDrive)
        assertEquals("iphone 15", IntentParser.buildCoreQueryWithoutSpecs(intent))
    }

    @Test
    fun `intent parser accepts hardware components for x99 searches`() {
        val intent = IntentParser.parse("x99")
        assertEquals("Hardware e PC", intent.detectedCategory)
        assertNull(intent.estimatedMinMainItemPrice)

        val motherboardOffer = ProductOffer(
            id = "ali_x99_1",
            externalId = "x99_1",
            store = StoreType.ALIEXPRESS,
            title = "Placa Mãe Machinist X99 PR9 LGA 2011-3 DDR4 Kit Xeon + Cooler",
            priceBrl = 289.90,
            imageUrl = "https://example.com/x99.jpg",
            rawUrl = "https://pt.aliexpress.com/item/123.html",
            affiliateUrl = "https://pt.aliexpress.com/item/123.html",
        )
        val coolerOffer = motherboardOffer.copy(
            id = "ali_x99_2",
            title = "CPU Air Cooler, X79, X99 3Pin 4Pin Processador",
            priceBrl = 63.81,
        )
        val tinyBracketOffer = motherboardOffer.copy(
            id = "ali_x99_3",
            title = "Suporte de montagem do cooler da cpu, acessórios de X99 LGA 2011",
            priceBrl = 14.25,
        )

        val evaluatedMb = IntentParser.evaluateAndScore(motherboardOffer, intent, smartFilterEnabled = true)
        val evaluatedCooler = IntentParser.evaluateAndScore(coolerOffer, intent, smartFilterEnabled = true)
        val evaluatedBracket = IntentParser.evaluateAndScore(tinyBracketOffer, intent, smartFilterEnabled = true)

        assertNotNull(evaluatedMb)
        assertEquals(MatchLevel.HIGH, evaluatedMb?.matchLevel)
        assertNotNull(evaluatedCooler)
        assertNull(evaluatedBracket)
    }

    @Test
    fun `universal filter rejects chair parts and simplifies multi-word queries`() {
        val chairIntent = IntentParser.parse("cadeira gamer")
        val realChair = ProductOffer(
            id = "sh_1",
            externalId = "1",
            store = StoreType.SHOPEE,
            title = "Cadeira Gamer Ergonômica Reclinável Escritório",
            priceBrl = 689.90,
            imageUrl = "https://example.com/c.jpg",
            rawUrl = "https://shopee.com.br/item/1",
            affiliateUrl = "https://shopee.com.br/item/1",
        )
        val rodPart = realChair.copy(
            id = "sh_2",
            title = "Suporte Haste T para encosto cadeira Gamer Ergonômica",
            priceBrl = 54.90,
        )
        val pistonPart = realChair.copy(
            id = "sh_3",
            title = "Pistão Universal A Gás Cl 3 150kg 120mm P/ Cadeira Gamer",
            priceBrl = 41.00,
        )

        assertNotNull(IntentParser.evaluateAndScore(realChair, chairIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(rodPart, chairIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(pistonPart, chairIntent, smartFilterEnabled = true))

        val dispenserIntent = IntentParser.parse("Bebedouro agua gelada")
        val simplified = IntentParser.buildSimplifiedQueries(dispenserIntent)
        assertTrue(simplified.contains("bebedouro agua"))
        assertTrue(simplified.contains("bebedouro"))
    }

    @Test
    fun `currency parser handles Brazilian and standard decimal formats`() {
        assertEquals(1499.90, CurrencyFormatter.parseBrlInput("R$ 1.499,90") ?: 0.0, 0.001)
        assertEquals(89.50, CurrencyFormatter.parseBrlInput("89,50") ?: 0.0, 0.001)
        assertNull(CurrencyFormatter.parseBrlInput("abc"))
    }

    @Test
    fun `signature utils produce deterministic hex hashes`() {
        val header = SignatureUtils.buildShopeeAuthHeader(
            appId = "12345",
            appSecret = "secret",
            timestampSeconds = 1700000000L,
            jsonPayload = "{\"query\":\"{}\"}",
        )
        assertTrue(header.startsWith("SHA256 Credential=12345, Timestamp=1700000000, Signature="))
        val aliSig = SignatureUtils.signAliExpressParams(
            mapOf("b" to "2", "a" to "1"),
            "test_secret",
        )
        assertEquals(64, aliSig.length)
    }
}
