package com.example

import com.example.data.remote.AliExpressAffiliateClient
import com.example.data.remote.MercadoLivreClient
import com.example.data.remote.ShopeeAffiliateClient
import com.example.data.remote.ShopeeCampaignNode
import com.example.data.remote.ShopeeShopOfferNode
import com.example.data.remote.SignatureUtils
import com.example.data.repository.StoreRepository
import com.example.domain.logic.AutocompleteSource
import com.example.domain.logic.CurrencyFormatter
import com.example.domain.logic.IntentParser
import com.example.domain.logic.SearchAutocompleteEngine
import com.example.domain.model.CouponOffer
import com.example.domain.model.CouponStoreFeedState
import com.example.domain.model.CouponStoreFilter
import com.example.domain.model.MatchLevel
import com.example.domain.model.ProductOffer
import com.example.domain.model.SortOption
import com.example.domain.model.StoreError
import com.example.domain.model.StoreFeedState
import com.example.domain.model.StoreType
import com.example.ui.screens.coupons.COUPON_SUPPORTED_STORES
import com.example.ui.screens.coupons.CouponsUiState
import com.example.ui.screens.search.SearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `smartv canonicalizes to smart tv accepts real tvs and blocks speakers hds and remotes`() {
        val intent = IntentParser.parse("smartv")
        assertEquals("smart tv", intent.searchQuery)
        assertEquals("TVs", intent.detectedCategory)

        val baseOffer = ProductOffer(
            id = "tv_1",
            externalId = "1",
            store = StoreType.SHOPEE,
            title = "Smart TV 50 LG 4K UHD ThinQ AI WebOS Controle Remoto Smart Magic",
            priceBrl = 2199.0,
            imageUrl = "https://example.com/tv.jpg",
            rawUrl = "https://shopee.com.br/item/1",
            affiliateUrl = "https://shopee.com.br/item/1",
        )
        val philcoWithConverter = baseOffer.copy(
            id = "tv_2",
            title = "Smart TV 32 Philco LED HD Roku TV Conversor Digital Integrado",
            priceBrl = 1099.0,
        )
        val televisorAlias = baseOffer.copy(
            id = "tv_3",
            store = StoreType.ALIEXPRESS,
            title = "Televisor 43 Polegadas Full HD Android TV LED Wi-Fi",
            priceBrl = 1349.0,
        )
        val speakerSpam = baseOffer.copy(
            id = "spam_1",
            title = "Caixa de Som Speaker P2 USB para Computador e Notebook Smartv",
            priceBrl = 109.90,
        )
        val hddSpam = baseOffer.copy(
            id = "spam_2",
            title = "Hd Externo 1tera ou 500gb Portátil Usb 3.0 Para Pc Notebook Smartv",
            priceBrl = 339.0,
        )
        val remoteSpam = baseOffer.copy(
            id = "spam_3",
            title = "Controle Remoto Original para Smart TV LG ThinQ AI",
            priceBrl = 59.90,
        )
        val tvBoxSpam = baseOffer.copy(
            id = "spam_4",
            title = "Smart TV Box MXQ Pro 4K 5G Android 11 Transforma TV em Smart",
            priceBrl = 520.0,
        )

        assertNotNull(IntentParser.evaluateAndScore(baseOffer, intent, smartFilterEnabled = true))
        assertNotNull(IntentParser.evaluateAndScore(philcoWithConverter, intent, smartFilterEnabled = true))
        assertNotNull(IntentParser.evaluateAndScore(televisorAlias, intent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(speakerSpam, intent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(hddSpam, intent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(remoteSpam, intent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(tvBoxSpam, intent, smartFilterEnabled = true))
    }

    @Test
    fun `glued electronics queries canonicalize and preserve directional brand accuracy`() {
        assertEquals("air fryer", IntentParser.parse("airfryer").searchQuery)
        assertEquals("notebook", IntentParser.parse("notbook").searchQuery)
        assertEquals("fone bluetooth", IntentParser.parse("fonebluetooth").searchQuery)
        assertEquals("caixa de som", IntentParser.parse("caixadesom").searchQuery)
        assertEquals("tv box", IntentParser.parse("tvbox").searchQuery)
        assertEquals("micro ondas", IntentParser.parse("microondas").searchQuery)
        assertEquals("ar condicionado", IntentParser.parse("arcondicionado").searchQuery)
        assertEquals("placa mae", IntentParser.parse("placamae").searchQuery)
        assertEquals("iphone 15", IntentParser.parse("iphone15").searchQuery)
        assertEquals("galaxy s24", IntentParser.parse("galaxys24").searchQuery)
        assertEquals("rtx 4060", IntentParser.parse("rtx4060").searchQuery)

        // Directional synonyms: "celular" accepts Galaxy/Smartphone, but "iphone 15" rejects Motorola
        val genericPhoneIntent = IntentParser.parse("celular")
        val iphoneIntent = IntentParser.parse("iphone 15")
        val motoOffer = ProductOffer(
            id = "m_1",
            externalId = "m1",
            store = StoreType.MERCADO_LIVRE,
            title = "Smartphone Motorola Moto G15 128GB Tela LCD 6.5 Micro SD",
            priceBrl = 899.0,
            imageUrl = "https://example.com/m.jpg",
            rawUrl = "https://www.mercadolivre.com.br/p/MLB2",
            affiliateUrl = "https://www.mercadolivre.com.br/p/MLB2",
        )
        assertNotNull(IntentParser.evaluateAndScore(motoOffer, genericPhoneIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(motoOffer, iphoneIntent, smartFilterEnabled = true))

        // Leading-subject vs spec tolerance: smartwatch mentioning strap passes; strap listing rejected
        val watchIntent = IntentParser.parse("smartwatch")
        val realWatch = motoOffer.copy(
            id = "w_1",
            title = "Smartwatch Amazfit Bip 5 GPS AMOLED Pulseira Silicone Preto",
            priceBrl = 499.0,
        )
        val watchStrap = motoOffer.copy(
            id = "w_2",
            title = "Pulseira Silicone 22mm Compatível com Smartwatch Amazfit Bip 5",
            priceBrl = 79.0,
        )
        assertNotNull(IntentParser.evaluateAndScore(realWatch, watchIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(watchStrap, watchIntent, smartFilterEnabled = true))

        // Air Fryer mentioning bonus silicone mold passes; standalone silicone mold rejected
        val fryerIntent = IntentParser.parse("airfryer")
        val realFryer = motoOffer.copy(
            id = "af_1",
            title = "Fritadeira Elétrica Air Fryer Mondial 5L + Forma Silicone Brinde",
            priceBrl = 349.0,
        )
        val moldOnly = motoOffer.copy(
            id = "af_2",
            title = "Forma Silicone Reutilizável para Air Fryer 5L",
            priceBrl = 150.0,
        )
        assertNotNull(IntentParser.evaluateAndScore(realFryer, fryerIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(moldOnly, fryerIntent, smartFilterEnabled = true))
    }

    @Test
    fun `precision rules enforce strict models variants specs used demotion outliers fuzzy typos and aliexpress english`() {
        // 1. Fuzzy typo correction
        assertEquals("motorola", IntentParser.parse("motorolla").searchQuery)
        assertEquals("electrolux", IntentParser.parse("eletrolux").searchQuery)
        assertEquals("playstation 5", IntentParser.parse("playstetion 5").searchQuery)
        assertEquals("parafusadeira", IntentParser.parse("parafuzadeira").searchQuery)

        val baseOffer = ProductOffer(
            id = "p_1",
            externalId = "1",
            store = StoreType.MERCADO_LIVRE,
            title = "Apple iPhone 15 256GB Preto Novo Lacrado",
            priceBrl = 4799.0,
            imageUrl = "https://example.com/1.jpg",
            rawUrl = "https://www.mercadolivre.com.br/p/MLB1",
            affiliateUrl = "https://www.mercadolivre.com.br/p/MLB1",
        )

        // 2. Strict model & variant enforcement
        val iphone15Intent = IntentParser.parse("iPhone 15 256GB")
        val iphone14 = baseOffer.copy(id = "p_2", title = "Apple iPhone 14 256GB Preto")
        val iphone15_128 = baseOffer.copy(id = "p_3", title = "Apple iPhone 15 128GB Preto")
        val iphone15Used = baseOffer.copy(id = "p_4", title = "Apple iPhone 15 256GB Preto Seminovo Vitrine")
        val iphone15Broken = baseOffer.copy(id = "p_5", title = "Apple iPhone 15 256GB Com Defeito Para Retirada de Pecas")

        val s256 = IntentParser.evaluateAndScore(baseOffer, iphone15Intent, smartFilterEnabled = true)
        val s128 = IntentParser.evaluateAndScore(iphone15_128, iphone15Intent, smartFilterEnabled = true)
        val sUsed = IntentParser.evaluateAndScore(iphone15Used, iphone15Intent, smartFilterEnabled = true)

        assertNotNull(s256)
        assertNull(IntentParser.evaluateAndScore(iphone14, iphone15Intent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(iphone15Broken, iphone15Intent, smartFilterEnabled = true))
        assertNotNull(s128)
        assertNotNull(sUsed)
        assertTrue((s256?.matchScore ?: 0) > (s128?.matchScore ?: 0))
        assertTrue((s256?.matchScore ?: 0) > (sUsed?.matchScore ?: 0))

        // Variant enforcement: "Galaxy S24 Ultra" rejects base "Galaxy S24"
        val ultraIntent = IntentParser.parse("Galaxy S24 Ultra")
        val realUltra = baseOffer.copy(id = "u_1", title = "Samsung Galaxy S24 Ultra 5G 256GB Titânio", priceBrl = 5899.0)
        val baseS24 = baseOffer.copy(id = "u_2", title = "Samsung Galaxy S24 5G 256GB Preto", priceBrl = 3699.0)
        assertNotNull(IntentParser.evaluateAndScore(realUltra, ultraIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(baseS24, ultraIntent, smartFilterEnabled = true))

        // 3. Voltage attribute precision (220v beats 127v)
        val fryer220Intent = IntentParser.parse("Air Fryer 220v")
        val fryer220 = baseOffer.copy(id = "v_1", title = "Fritadeira Air Fryer Mondial 5L 220v", priceBrl = 329.0)
        val fryer127 = baseOffer.copy(id = "v_2", title = "Fritadeira Air Fryer Mondial 5L 127v", priceBrl = 329.0)
        val score220 = IntentParser.evaluateAndScore(fryer220, fryer220Intent, smartFilterEnabled = true)?.matchScore ?: 0
        val score127 = IntentParser.evaluateAndScore(fryer127, fryer220Intent, smartFilterEnabled = true)?.matchScore ?: 0
        assertTrue(score220 > score127)

        // 4. Batch median-price outlier filter
        val espressoIntent = IntentParser.parse("cafeteira expresso")
        val batch = listOf(
            baseOffer.copy(id = "e_1", title = "Cafeteira Expresso Oster", priceBrl = 899.0),
            baseOffer.copy(id = "e_2", title = "Cafeteira Expresso Philco", priceBrl = 699.0),
            baseOffer.copy(id = "e_3", title = "Cafeteira Expresso Mondial", priceBrl = 799.0),
            baseOffer.copy(id = "e_4", title = "Cafeteira Expresso Electrolux", priceBrl = 949.0),
            baseOffer.copy(id = "e_5", title = "Cafeteira Expresso Tramontina", priceBrl = 1199.0),
            baseOffer.copy(id = "e_spam", title = "Cafeteira Expresso Borracha Anel", priceBrl = 39.0),
        )
        val filteredBatch = IntentParser.filterPriceOutliers(batch, espressoIntent, smartFilterEnabled = true)
        assertEquals(5, filteredBatch.size)
        assertTrue(filteredBatch.none { it.id == "e_spam" })

        // 5. AliExpress English fallback queries & English title matching
        val drillIntent = IntentParser.parse("parafusadeira")
        val enQueries = IntentParser.buildAliExpressEnglishQueries(drillIntent)
        assertTrue(enQueries.contains("cordless electric drill"))
        val aliDrill = baseOffer.copy(
            id = "ali_drill",
            store = StoreType.ALIEXPRESS,
            title = "Brushless Cordless Electric Drill 21V Rechargeable",
            priceBrl = 189.0,
        )
        assertNotNull(IntentParser.evaluateAndScore(aliDrill, drillIntent, smartFilterEnabled = true))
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

    @Test
    fun `search ui state computes best deal savings and filters by store and free shipping`() {
        val mlOffer = ProductOffer(
            id = "ml_1",
            externalId = "1",
            store = StoreType.MERCADO_LIVRE,
            title = "Smart TV 50 LG 4K",
            priceBrl = 2299.0,
            imageUrl = "https://example.com/1.jpg",
            rawUrl = "https://ml.com/1",
            affiliateUrl = "https://ml.com/1",
            freeShipping = true,
        )
        val shopeeOffer = mlOffer.copy(
            id = "sh_1",
            store = StoreType.SHOPEE,
            priceBrl = 2099.0,
            freeShipping = false,
        )
        val aliOffer = mlOffer.copy(
            id = "ali_1",
            store = StoreType.ALIEXPRESS,
            priceBrl = 2499.0,
            freeShipping = true,
        )

        val feeds = mapOf(
            StoreType.MERCADO_LIVRE to StoreFeedState(StoreType.MERCADO_LIVRE, items = listOf(mlOffer), respondedAtMs = 100L),
            StoreType.SHOPEE to StoreFeedState(StoreType.SHOPEE, items = listOf(shopeeOffer), respondedAtMs = 200L),
            StoreType.ALIEXPRESS to StoreFeedState(StoreType.ALIEXPRESS, items = listOf(aliOffer), respondedAtMs = 300L),
        )

        val stateAll = SearchUiState(
            hasSearched = true,
            storeFeeds = feeds,
        )
        val bestAll = stateAll.computeBestDeal(stateAll.orderedStores)
        assertNotNull(bestAll)
        assertEquals("sh_1", bestAll?.bestOffer?.id)
        assertEquals(StoreType.MERCADO_LIVRE, bestAll?.runnerUpStore)
        assertEquals(200.0, bestAll?.savingsVsRunnerUpBrl ?: 0.0, 0.01)
        assertEquals(3, bestAll?.lowestByStore?.size)

        // Free-shipping filter excludes Shopee paid-shipping offer so ML becomes best deal
        val stateFree = stateAll.copy(freeShippingOnly = true)
        val freeOrdered = stateFree.orderedStores
        val bestFree = stateFree.computeBestDeal(freeOrdered)
        assertNotNull(bestFree)
        assertEquals("ml_1", bestFree?.bestOffer?.id)
        assertEquals(StoreType.ALIEXPRESS, bestFree?.runnerUpStore)
        assertEquals(200.0, bestFree?.savingsVsRunnerUpBrl ?: 0.0, 0.01)

        // Store filter hides Mercado Livre & AliExpress
        val stateOnlyShopee = stateAll.copy(enabledStores = setOf(StoreType.SHOPEE))
        assertEquals(1, stateOnlyShopee.orderedStores.size)
        assertEquals(StoreType.SHOPEE, stateOnlyShopee.orderedStores.first().store)
    }

    @Test
    fun `relevance ranking multi-pack detection plural stemming and local autocomplete work accurately`() {
        // #3 Relevance ranking favors quality (free shipping, rating, sales) and lower price on ties
        val expensiveBasic = ProductOffer(
            id = "o_1",
            externalId = "1",
            store = StoreType.MERCADO_LIVRE,
            title = "Smart TV 50 LG 4K",
            priceBrl = 2599.0,
            imageUrl = "https://example.com/1.jpg",
            rawUrl = "https://ml.com/1",
            affiliateUrl = "https://ml.com/1",
            matchScore = 95,
            freeShipping = false,
            soldCount = 10,
        )
        val cheaperBetter = expensiveBasic.copy(
            id = "o_2",
            priceBrl = 2199.0,
            freeShipping = true,
            rating = 4.8,
            soldCount = 120,
        )
        val sameQualityCheaper = cheaperBetter.copy(
            id = "o_3",
            priceBrl = 2099.0,
        )
        val ranked = StoreRepository.rankOffers(
            listOf(expensiveBasic, cheaperBetter, sameQualityCheaper),
            SortOption.RELEVANCE,
        )
        assertEquals(listOf("o_3", "o_2", "o_1"), ranked.map { it.id })

        // #4 Multi-pack / wholesale detection
        val chairIntent = IntentParser.parse("cadeira gamer")
        val singleChair = expensiveBasic.copy(
            id = "c_1",
            title = "Cadeira Gamer Ergonômica Reclinável Preta",
            priceBrl = 699.0,
        )
        val packFourChairs = singleChair.copy(
            id = "c_4",
            title = "Kit 4 Cadeiras Gamer Ergonômicas Reclináveis",
            priceBrl = 2599.0,
        )
        val wholesaleChairs = singleChair.copy(
            id = "c_bulk",
            title = "Atacado Lote 10 Cadeiras Gamer Revenda",
            priceBrl = 5999.0,
        )
        val scoredSingle = IntentParser.evaluateAndScore(singleChair, chairIntent, smartFilterEnabled = true)
        val scoredPack4 = IntentParser.evaluateAndScore(packFourChairs, chairIntent, smartFilterEnabled = true)
        assertNotNull(scoredSingle)
        assertNotNull(scoredPack4)
        assertTrue((scoredSingle?.matchScore ?: 0) > (scoredPack4?.matchScore ?: 0))
        assertNull(IntentParser.evaluateAndScore(wholesaleChairs, chairIntent, smartFilterEnabled = true))

        // When user explicitly asks for "kit 4 cadeiras", multi-pack is NOT demoted
        val kitIntent = IntentParser.parse("kit 4 cadeiras gamer")
        val scoredKitWanted = IntentParser.evaluateAndScore(packFourChairs, kitIntent, smartFilterEnabled = true)
        assertNotNull(scoredKitWanted)
        assertTrue((scoredKitWanted?.matchScore ?: 0) >= 80)

        // #5a Portuguese plural/singular stemming
        assertEquals("parafusadeira", IntentParser.stemPortugueseWord("parafusadeiras"))
        assertEquals("fogao", IntentParser.stemPortugueseWord("fogoes"))
        assertEquals("televisor", IntentParser.stemPortugueseWord("televisores"))
        assertEquals("airpods", IntentParser.stemPortugueseWord("airpods"))
        val pluralDrillIntent = IntentParser.parse("parafusadeiras bosch")
        assertEquals("Ferramentas", pluralDrillIntent.detectedCategory)
        val singularDrillOffer = singleChair.copy(
            id = "d_1",
            title = "Parafusadeira e Furadeira Bosch GSR 120-LI 12V",
            priceBrl = 429.0,
        )
        val scoredDrill = IntentParser.evaluateAndScore(singularDrillOffer, pluralDrillIntent, smartFilterEnabled = true)
        assertNotNull(scoredDrill)
        assertEquals(MatchLevel.HIGH, scoredDrill?.matchLevel)

        // #5b Instant local autocomplete
        val typoSuggestions = SearchAutocompleteEngine.suggest(
            rawInput = "smartv",
            recentSearches = listOf("Smart TV 50 LG"),
            liveTrends = listOf("Smart TV 43"),
        )
        assertTrue(typoSuggestions.isNotEmpty())
        assertEquals(AutocompleteSource.CORRECTION, typoSuggestions.first().source)
        assertEquals("smart tv", typoSuggestions.first().query)
        assertTrue(typoSuggestions.any { it.source == AutocompleteSource.RECENT && it.query == "Smart TV 50 LG" })

        val prefixSuggestions = SearchAutocompleteEngine.suggest(
            rawInput = "airf",
            recentSearches = emptyList(),
            liveTrends = emptyList(),
        )
        assertTrue(prefixSuggestions.any { it.query.contains("Air Fryer", ignoreCase = true) })
    }

    @Test
    fun `mercado livre promo url resolver produces clean direct listing links for all card formats`() {
        // 1. Sponsored/ad click1 tracker URL -> resolves directly to canonical catalog PDP with wid
        assertEquals(
            "https://www.mercadolivre.com.br/p/MLB28912345?wid=MLB5123456789",
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "click1.mercadolivre.com.br/mclics/clicks/external/MLB/count",
                urlParams = "?e=xyz&pdp_filters=deal%3AMLB779362-1",
                urlFragments = "#polycard_client=offers&wid=MLB5123456789&sid=offers",
                itemId = "MLB5123456789",
                productId = "MLB28912345",
            ),
        )

        // 2. Relative slug without scheme or leading slash -> full https://www.mercadolivre.com.br/...
        assertEquals(
            "https://www.mercadolivre.com.br/smart-tv-lg-50/p/MLB28912345",
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "smart-tv-lg-50/p/MLB28912345",
            ),
        )

        // 3. Polycard URL without scheme + noisy #polycard_client fragment -> clean PDP preserving wid
        assertEquals(
            "https://www.mercadolivre.com.br/smart-tv-lg-50/p/MLB28912345?wid=MLB5123456789",
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "www.mercadolivre.com.br/smart-tv-lg-50/p/MLB28912345",
                urlParams = "?pdp_filters=deal:MLB779362-1&position=3",
                urlFragments = "#polycard_client=offers&wid=MLB5123456789&sid=offers",
            ),
        )

        // 4. App deep link meli:// -> canonical produto.mercadolivre.com.br item URL
        assertEquals(
            "https://produto.mercadolivre.com.br/MLB-5123456789",
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "meli://item?id=MLB5123456789",
                itemId = "MLB5123456789",
            ),
        )

        // 5. Relative User-Product /up/MLBU... link -> full https://www.mercadolivre.com.br/up/...
        assertEquals(
            "https://www.mercadolivre.com.br/up/MLBU1234567890",
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "/up/MLBU1234567890?tracking_id=abc#polycard_client=offers",
            ),
        )

        // 6. Non-product /ofertas hub link rejected if no IDs, or recovered from explicit itemId
        assertNull(
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "https://www.mercadolivre.com.br/ofertas",
            ),
        )
        assertEquals(
            "https://produto.mercadolivre.com.br/MLB-5123456789",
            MercadoLivreClient.resolveMercadoLivreProductUrl(
                rawUrl = "https://www.mercadolivre.com.br/ofertas",
                itemId = "MLB5123456789",
            ),
        )
    }

    @Test
    fun `aliexpress promo filter blocks phone cases screen protectors and cables while keeping real products`() {
        // Blocked phone cases, screen protectors, watch straps, and cables
        assertTrue(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Capa Silicone Líquido Para iPhone 15 14 13 Pro Max"))
        assertTrue(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Shockproof Magnetic Magsafe Clear Case For iPhone 16 Pro"))
        assertTrue(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Película de Vidro Temperado 9D para Redmi Note 13"))
        assertTrue(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Protetor de Lente de Câmera para Samsung Galaxy S24"))
        assertTrue(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Cabo USB Tipo C 100W Carregamento Rápido 1m"))
        assertTrue(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Pulseira Silicone 22mm para Amazfit Smartwatch"))

        // Allowed real promo products (even if they mention silicone strap or charging case)
        assertFalse(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Smartwatch Amazfit Bip 5 GPS AMOLED Pulseira Silicone"))
        assertFalse(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Fone de Ouvido Bluetooth Lenovo GM2 Pro TWS Sem Fio"))
        assertFalse(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Mouse Gamer Sem Fio Attack Shark X11 22000 DPI"))
        assertFalse(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Parafusadeira Elétrica Sem Fio 21V Brushless Maleta"))
        assertFalse(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("Projetor Portátil 4K HY300 Android 11 WiFi Bluetooth"))
        assertFalse(AliExpressAffiliateClient.isPromoCaseOrTrivialAccessory("SSD NVMe M.2 1TB PCIe 4.0 Leitura 7000MB/s"))
    }

    @Test
    fun `microphone search keeps real shopee lapel mics with compatible-with titles and blocks earbuds with mic`() {
        val micIntent = IntentParser.parse("Microfone")
        assertEquals("Áudio", micIntent.detectedCategory)
        // Must NOT prepend "fone bluetooth" onto "Microfone"
        assertNull(IntentParser.buildCategoryRecoveryQuery(micIntent))

        val shopeeLapelMic = ProductOffer(
            id = "sh_mic_1",
            externalId = "101",
            store = StoreType.SHOPEE,
            title = "Microfone de Lapela Sem Fio Duplo Compatível com iPhone e Android Tipo C",
            priceBrl = 24.90,
            imageUrl = "https://example.com/mic1.jpg",
            rawUrl = "https://shopee.com.br/item/101",
            affiliateUrl = "https://shopee.com.br/item/101",
        )
        val shopeeCheapMicForIphone = shopeeLapelMic.copy(
            id = "sh_mic_2",
            title = "Microfone Lapela Sem Fio K9 para iPhone Celular Gravação Vídeo",
            priceBrl = 19.90,
        )
        val shopeeFoamAccessory = shopeeLapelMic.copy(
            id = "sh_mic_acc",
            title = "Espuma Protetora para Microfone de Lapela Kit 5",
            priceBrl = 12.00,
        )
        val aliEarbudsWithMic = shopeeLapelMic.copy(
            id = "ali_earbud",
            store = StoreType.ALIEXPRESS,
            title = "Lenovo LP40 Pro Fones de ouvido sem fio Bluetooth 5.3 com Microfone",
            priceBrl = 37.69,
        )

        assertNotNull(IntentParser.evaluateAndScore(shopeeLapelMic, micIntent, smartFilterEnabled = true))
        assertNotNull(IntentParser.evaluateAndScore(shopeeCheapMicForIphone, micIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(shopeeFoamAccessory, micIntent, smartFilterEnabled = true))
        assertNull(IntentParser.evaluateAndScore(aliEarbudsWithMic, micIntent, smartFilterEnabled = true))
    }

    @Test
    fun `coupons ui state interleaves all three stores prioritizes ml listing coupons filters code only and parses badges`() {
        assertEquals(
            listOf(StoreType.MERCADO_LIVRE, StoreType.SHOPEE, StoreType.ALIEXPRESS),
            COUPON_SUPPORTED_STORES,
        )

        val aliCodeCoupon = CouponOffer(
            id = "ali_c1",
            store = StoreType.ALIEXPRESS,
            title = "Fone Bluetooth Lenovo GM2 Pro",
            code = "BRSAVE15",
            discountLabel = "R$ 15 OFF",
            minSpendLabel = "R$ 120",
            affiliateUrl = "https://s.click.aliexpress.com/e/demo1",
            isDirectClaim = false,
        )
        val aliSecondCoupon = CouponOffer(
            id = "ali_c2",
            store = StoreType.ALIEXPRESS,
            title = "Mouse Gamer Attack Shark",
            code = "MOUSE10",
            discountLabel = "R$ 10 OFF",
            affiliateUrl = "https://s.click.aliexpress.com/e/demo2",
            isDirectClaim = false,
        )
        val shopeeDeal = CouponOffer(
            id = "sh_c1",
            store = StoreType.SHOPEE,
            title = "Caixa de Som Bluetooth",
            code = null,
            discountLabel = "40% OFF",
            productPriceBrl = 89.90,
            originalPriceBrl = 149.90,
            affiliateUrl = "https://s.shopee.com.br/demo1",
            isDirectClaim = true,
        )
        val mlListingCoupon = CouponOffer(
            id = "ml_c1",
            store = StoreType.MERCADO_LIVRE,
            title = "Air Fryer Mondial 5L",
            code = null,
            discountLabel = "Cupom 10% OFF",
            productPriceBrl = 329.0,
            originalPriceBrl = 449.0,
            affiliateUrl = "https://www.mercadolivre.com.br/p/MLB123?matt_word=ScanShop",
            isDirectClaim = true,
            hasListingCoupon = true,
        )
        val mlDiscountDeal = CouponOffer(
            id = "ml_c2",
            store = StoreType.MERCADO_LIVRE,
            title = "Smart TV 43 Full HD",
            code = null,
            discountLabel = "25% OFF",
            productPriceBrl = 1399.0,
            originalPriceBrl = 1899.0,
            affiliateUrl = "https://www.mercadolivre.com.br/p/MLB456?matt_word=ScanShop",
            isDirectClaim = true,
            hasListingCoupon = false,
        )

        val baseState = CouponsUiState(
            storeFeeds = mapOf(
                StoreType.ALIEXPRESS to CouponStoreFeedState(StoreType.ALIEXPRESS, items = listOf(aliCodeCoupon, aliSecondCoupon)),
                StoreType.SHOPEE to CouponStoreFeedState(StoreType.SHOPEE, items = listOf(shopeeDeal)),
                StoreType.MERCADO_LIVRE to CouponStoreFeedState(StoreType.MERCADO_LIVRE, items = listOf(mlDiscountDeal, mlListingCoupon)),
            ),
        )

        // Interleaves AliExpress, Mercado Livre (listing coupon prioritized first!), and Shopee
        val allVisible = baseState.visibleCoupons
        assertEquals(listOf("ali_c1", "ml_c1", "sh_c1", "ali_c2", "ml_c2"), allVisible.map { it.id })

        // "Só com código" keeps only coupons with a real copyable code (AliExpress)
        val codeOnlyVisible = baseState.copy(codeOnly = true).visibleCoupons
        assertEquals(listOf("ali_c1", "ali_c2"), codeOnlyVisible.map { it.id })
        assertTrue(codeOnlyVisible.all { it.hasCopyableCode })

        // Store filters: Mercado Livre, Shopee, AliExpress
        val mlOnly = baseState.copy(selectedStoreFilter = CouponStoreFilter.MERCADO_LIVRE).visibleCoupons
        assertEquals(listOf("ml_c1", "ml_c2"), mlOnly.map { it.id })

        val shopeeOnly = baseState.copy(selectedStoreFilter = CouponStoreFilter.SHOPEE).visibleCoupons
        assertEquals(listOf("sh_c1"), shopeeOnly.map { it.id })

        val aliOnly = baseState.copy(selectedStoreFilter = CouponStoreFilter.ALIEXPRESS).visibleCoupons
        assertEquals(listOf("ali_c1", "ali_c2"), aliOnly.map { it.id })

        // Instant accent-insensitive local search matches code, title, or discount label
        val byCode = baseState.copy(searchQuery = "brsave15").visibleCoupons
        assertEquals(listOf("ali_c1"), byCode.map { it.id })

        val byMlTitle = baseState.copy(searchQuery = "air fryer").visibleCoupons
        assertEquals(listOf("ml_c1"), byMlTitle.map { it.id })

        // Expired or blank Shopee campaigns are rejected before emitting
        val nowMs = 1_750_000_000_000L
        val expiredNode = ShopeeCampaignNode(
            offerName = "Campanha Expirada",
            offerLink = "https://s.shopee.com.br/expired",
            periodEndTime = (nowMs / 1000L) - 3600L,
        )
        assertNull(ShopeeAffiliateClient.parseShopeeCampaignToCoupon(expiredNode, nowMs = nowMs))
        assertNull(
            ShopeeAffiliateClient.parseShopeeCampaignToCoupon(
                ShopeeCampaignNode(offerName = "  ", offerLink = "https://s.shopee.com.br/blank"),
                nowMs = nowMs,
            ),
        )
        assertNull(
            ShopeeAffiliateClient.parseShopeeShopOfferToCoupon(
                ShopeeShopOfferNode(
                    shopName = "Loja Expirada",
                    offerLink = "https://s.shopee.com.br/shop",
                    periodEndTime = (nowMs / 1000L) - 600L,
                ),
                nowMs = nowMs,
            ),
        )

        // AliExpress descriptive promo_code_info value parsing extracts discount amount accurately
        assertEquals("US$ 3", AliExpressAffiliateClient.formatAliExpressMoneyLabel("On order over USD 20, get USD 3 off"))
        assertEquals("R$ 15", AliExpressAffiliateClient.formatAliExpressMoneyLabel("BRL 15"))
        assertEquals("R$ 25,50", AliExpressAffiliateClient.formatAliExpressMoneyLabel("R$ 25,50"))

        // Shopee product-to-coupon mapping preserves photo, price, crossed-out original price, % OFF, and affiliate URL
        val shopeeProduct = ProductOffer(
            id = "shopee_999",
            externalId = "999",
            store = StoreType.SHOPEE,
            title = "Fone Bluetooth TWS Cancelamento Ruído",
            priceBrl = 79.90,
            originalPriceBrl = 159.80,
            imageUrl = "https://cf.shopee.com.br/file/demo.jpg",
            rawUrl = "https://shopee.com.br/item/999",
            affiliateUrl = "https://s.shopee.com.br/aff999",
            sellerName = "Loja Oficial Audio",
            rating = 4.9,
        )
        val mappedShopee = ShopeeAffiliateClient.offerToShopeeCoupon(shopeeProduct)
        assertNotNull(mappedShopee)
        assertEquals("50% OFF", mappedShopee?.discountLabel)
        assertEquals(79.90, mappedShopee?.productPriceBrl ?: 0.0, 0.01)
        assertEquals(159.80, mappedShopee?.originalPriceBrl ?: 0.0, 0.01)
        assertEquals("https://s.shopee.com.br/aff999", mappedShopee?.affiliateUrl)
        assertFalse(mappedShopee?.hasCopyableCode ?: true)

        // Mercado Livre listing coupon normalization & mapping
        assertEquals("Cupom 10% OFF", MercadoLivreClient.normalizeMercadoLivreCouponLabel("cupom 10% OFF"))
        assertEquals("Cupom R$ 25 OFF", MercadoLivreClient.normalizeMercadoLivreCouponLabel("R$ 25 OFF", fromExplicitCouponComponent = true))
        assertNull(MercadoLivreClient.normalizeMercadoLivreCouponLabel("Mais vendido"))

        val mlOfferWithCoupon = ProductOffer(
            id = "mercado_livre_MLB777",
            externalId = "MLB777",
            store = StoreType.MERCADO_LIVRE,
            title = "Cafeteira Expresso Oster",
            priceBrl = 699.0,
            originalPriceBrl = 999.0,
            imageUrl = "https://http2.mlstatic.com/D_NQ_NP_777-O.webp",
            rawUrl = "https://www.mercadolivre.com.br/p/MLB777",
            affiliateUrl = "https://www.mercadolivre.com.br/p/MLB777?matt_word=ScanShop",
            freeShipping = true,
            couponLabel = "Cupom R$ 40 OFF",
        )
        val mappedMlCoupon = MercadoLivreClient.offerToMercadoLivreCoupon(mlOfferWithCoupon)
        assertNotNull(mappedMlCoupon)
        assertTrue(mappedMlCoupon?.hasListingCoupon == true)
        assertEquals("Cupom R$ 40 OFF", mappedMlCoupon?.discountLabel)
        assertEquals("Frete grátis", mappedMlCoupon?.subtitle)
        assertEquals("https://www.mercadolivre.com.br/p/MLB777?matt_word=ScanShop", mappedMlCoupon?.affiliateUrl)

        val mappedMlDiscountOnly = MercadoLivreClient.offerToMercadoLivreCoupon(mlOfferWithCoupon.copy(couponLabel = null))
        assertNotNull(mappedMlDiscountOnly)
        assertFalse(mappedMlDiscountOnly?.hasListingCoupon == true)
        assertEquals("30% OFF", mappedMlDiscountOnly?.discountLabel)

        // CouponsUiState.storeErrors ignores StoreError.Empty / FilteredOut and surfaces only real failures
        val mixedErrorState = CouponsUiState(
            storeFeeds = mapOf(
                StoreType.ALIEXPRESS to CouponStoreFeedState(StoreType.ALIEXPRESS, error = StoreError.Empty),
                StoreType.SHOPEE to CouponStoreFeedState(StoreType.SHOPEE, error = StoreError.Network("Timeout")),
                StoreType.MERCADO_LIVRE to CouponStoreFeedState(StoreType.MERCADO_LIVRE, items = listOf(mlListingCoupon)),
            ),
        )
        assertEquals(listOf(StoreType.SHOPEE), mixedErrorState.storeErrors.map { it.store })
    }
}
