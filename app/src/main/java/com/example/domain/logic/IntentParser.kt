package com.example.domain.logic

import com.example.domain.model.MatchLevel
import com.example.domain.model.ProductOffer
import com.example.domain.model.SearchIntent
import java.text.Normalizer
import java.util.Locale

object IntentParser {

    private val knownBrands = mapOf(
        "apple" to "Apple",
        "iphone" to "Apple",
        "ipad" to "Apple",
        "macbook" to "Apple",
        "airpods" to "Apple",
        "samsung" to "Samsung",
        "galaxy" to "Samsung",
        "xiaomi" to "Xiaomi",
        "redmi" to "Xiaomi",
        "poco" to "Xiaomi",
        "motorola" to "Motorola",
        "moto" to "Motorola",
        "sony" to "Sony",
        "playstation" to "Sony",
        "ps5" to "Sony",
        "ps4" to "Sony",
        "jbl" to "JBL",
        "lg" to "LG",
        "philips" to "Philips",
        "philco" to "Philco",
        "mondial" to "Mondial",
        "arno" to "Arno",
        "electrolux" to "Electrolux",
        "brastemp" to "Brastemp",
        "consul" to "Consul",
        "dell" to "Dell",
        "lenovo" to "Lenovo",
        "asus" to "ASUS",
        "acer" to "Acer",
        "hp" to "HP",
        "nintendo" to "Nintendo",
        "xbox" to "Microsoft",
        "logitech" to "Logitech",
        "razer" to "Razer",
        "corsair" to "Corsair",
        "hyperx" to "HyperX",
        "garmin" to "Garmin",
        "amazfit" to "Amazfit",
        "stanley" to "Stanley",
        "makita" to "Makita",
        "bosch" to "Bosch",
        "dewalt" to "DeWalt",
        "nike" to "Nike",
        "adidas" to "Adidas",
        "asics" to "ASICS",
        "kindle" to "Amazon",
        "echo" to "Amazon",
        "alexa" to "Amazon",
        "gopro" to "GoPro",
        "dji" to "DJI",
        "nvidia" to "NVIDIA",
        "rtx" to "NVIDIA",
        "amd" to "AMD",
        "ryzen" to "AMD",
        "intel" to "Intel",
        "xeon" to "Intel",
        "machinist" to "Machinist",
        "huananzhi" to "Huananzhi",
        "qiyida" to "Qiyida",
        "gigabyte" to "Gigabyte",
        "msi" to "MSI",
        "asrock" to "ASRock",
        "kingston" to "Kingston",
        "bose" to "Bose",
        "anker" to "Anker",
        "qcy" to "QCY",
        "edifier" to "Edifier",
        "wap" to "WAP",
        "oster" to "Oster",
        "nespresso" to "Nespresso",
        "tramontina" to "Tramontina",
    )

    private val primaryProductAnchors = setOf(
        "iphone", "ipad", "macbook", "airpods", "galaxy", "redmi", "poco", "smartphone", "celular",
        "playstation", "ps5", "ps4", "xbox", "nintendo", "switch",
        "notebook", "laptop", "monitor", "tablet", "impressora",
        "smartwatch", "relogio", "garmin", "amazfit",
        "boombox", "headset", "headphone", "soundbar",
        "airfryer", "fritadeira", "aspirador", "cafeteira", "geladeira", "lavadora", "microondas",
        "parafusadeira", "furadeira", "esmerilhadeira", "serra",
        "bicicleta", "esteira", "tenis", "televisao", "projetor", "kindle", "gopro",
    )

    // PC components & hardware platforms (e.g., X99, Xeon, AM4, DDR4, B550, RTX) —
    // NEVER reject motherboards, coolers, RAM, PSUs or cables for these searches!
    private val pcHardwareKeywords = setOf(
        "x99", "x79", "b550", "b450", "a520", "b650", "h610", "b760", "z790", "am4", "am5",
        "lga", "2011", "xeon", "ryzen", "ddr4", "ddr5", "ddr3", "nvme", "ssd", "hdd",
        "placa mae", "motherboard", "placa de video", "gpu", "cpu", "processador",
        "memoria ram", "ram", "water cooler", "air cooler", "cooler", "gabinete",
        "fonte atx", "rtx", "gtx", "rx", "kit upgrade", "kit xeon",
    )

    // Tiny mounting accessories that pollute hardware searches like "x99" (e.g. R$ 14 cooler bracket)
    private val hardwareTinyLeadingWords = setOf(
        "suporte", "bracket", "backplate", "parafuso", "parafusos", "anel", "trava",
        "espelho", "adesivo", "pasta", "capa", "protetor", "adaptador", "cabo", "acessorio", "acessorios",
    )

    private val hardwareTinyAccessoryPhrases = setOf(
        "suporte de montagem", "suporte montagem", "suporte do cooler", "suporte cooler",
        "suporte para cooler", "acessorios de montagem", "acessorios do cooler",
        "anel de retencao", "anel retencao", "backplate", "io shield", "espelho traseiro",
        "parafuso", "parafusos", "pasta termica", "thermal pad",
    )

    private val hardwareCoreProductPhrases = setOf(
        "placa mae", "motherboard", "kit xeon", "kit x99", "kit x79", "kit upgrade",
        "combo", "processador", "xeon", "ryzen", "memoria", "ddr4", "ddr5", "ddr3",
        "placa de video", "rtx", "gtx", "ssd", "nvme", "water cooler", "air cooler",
    )

    private val specOnlyRegex = Regex("^\\d+(gb|tb|mb|w|v|hz|mah|mm|cm|l|kg|pol|\"|')$")

    private data class CategoryRule(
        val label: String,
        val recoveryPrefix: String,
        val keywords: Set<String>,
        val minMainItemPriceBrl: Double?,
        val applyFinishedDeviceAccessoryFilter: Boolean = true,
        val conflictingKeywords: Set<String> = emptySet(),
    )

    private val categoryRules = listOf(
        CategoryRule(
            label = "Hardware e PC",
            recoveryPrefix = "kit",
            keywords = pcHardwareKeywords,
            minMainItemPriceBrl = null,
            applyFinishedDeviceAccessoryFilter = false,
        ),
        CategoryRule(
            label = "Smartphones",
            recoveryPrefix = "smartphone",
            keywords = setOf("iphone", "galaxy", "smartphone", "celular", "redmi", "poco", "moto", "edge", "pixel"),
            minMainItemPriceBrl = 350.0,
            conflictingKeywords = setOf(
                "pen drive", "pendrive", "flash drive", "cartao de memoria", "cartao sd",
                "micro sd", "microsd", "hub usb", "hd externo", "ssd externo", "ssd nvme",
                "teclado", "mouse", "mochila", "camiseta", "smartwatch",
            ),
        ),
        CategoryRule(
            label = "Notebooks e Informática",
            recoveryPrefix = "notebook",
            keywords = setOf("notebook", "macbook", "laptop", "monitor", "tablet", "ipad", "impressora", "roteador"),
            minMainItemPriceBrl = 180.0,
            conflictingKeywords = setOf("mochila", "pasta executiva", "adesivo", "mesa dobravel"),
        ),
        CategoryRule(
            label = "Games",
            recoveryPrefix = "console",
            keywords = setOf("ps5", "ps4", "playstation", "xbox", "nintendo", "switch", "console", "steam"),
            minMainItemPriceBrl = 500.0,
            conflictingKeywords = setOf("camiseta", "caneca", "chaveiro", "poster", "luminaria"),
        ),
        CategoryRule(
            label = "TV e Vídeo",
            recoveryPrefix = "smart tv",
            keywords = setOf("smart tv", "televisao", "tv", "projetor", "soundbar", "chromecast", "fire tv"),
            minMainItemPriceBrl = 250.0,
            conflictingKeywords = setOf("controle remoto", "suporte parede", "rack", "painel madeira"),
        ),
        CategoryRule(
            label = "Áudio",
            recoveryPrefix = "caixa de som",
            keywords = setOf("fone", "headset", "headphone", "airpods", "earbuds", "caixa de som", "boombox", "flip", "charge", "microfone", "jbl"),
            minMainItemPriceBrl = 45.0,
        ),
        CategoryRule(
            label = "Casa e Cozinha",
            recoveryPrefix = "eletrodomestico",
            keywords = setOf(
                "air fryer", "airfryer", "fritadeira", "aspirador", "cafeteira", "liquidificador",
                "panela", "microondas", "geladeira", "frigobar", "lavadora", "ventilador",
                "ar condicionado", "bebedouro", "purificador", "climatizador", "umidificador", "aquecedor",
            ),
            minMainItemPriceBrl = 80.0,
        ),
        CategoryRule(
            label = "Móveis e Escritório",
            recoveryPrefix = "cadeira",
            keywords = setOf("cadeira", "cadeira gamer", "poltrona", "escrivaninha", "mesa", "sofa", "colchao"),
            minMainItemPriceBrl = 180.0,
            conflictingKeywords = setOf(
                "pistao", "haste", "rodinha", "rodizio", "estrela", "almofada", "capa cadeira",
                "suporte encosto", "suporte haste", "braco reposicao", "kit reparo",
            ),
        ),
        CategoryRule(
            label = "Ferramentas",
            recoveryPrefix = "ferramenta",
            keywords = setOf("parafusadeira", "furadeira", "serra", "esmerilhadeira", "lixadeira", "ferramentas", "compressor"),
            minMainItemPriceBrl = 60.0,
        ),
        CategoryRule(
            label = "Relógios e Wearables",
            recoveryPrefix = "smartwatch",
            keywords = setOf("smartwatch", "apple watch", "galaxy watch", "mi band", "garmin", "amazfit", "relogio"),
            minMainItemPriceBrl = 80.0,
        ),
        CategoryRule(
            label = "Esportes",
            recoveryPrefix = "esporte",
            keywords = setOf("bicicleta", "bike", "tenis", "esteira", "halter", "mochila", "barraca", "patinete"),
            minMainItemPriceBrl = 70.0,
        ),
    )

    // Spare-part / case phrases ONLY applied when the user is searching for a finished consumer device
    // (Smartphone, Notebook, Console, TV, Audio, Appliance, etc.) — NOT for PC components like X99!
    private val deviceAccessoryPhrases = setOf(
        "capinha",
        "pelicula",
        "vidro temperado",
        "bumper",
        "bateria reposicao",
        "bateria compativel",
        "tela lcd",
        "display frontal",
        "touch screen",
        "placa mae",
        "motherboard",
        "peca reposicao",
        "caixa vazia",
        "bolsa transporte",
        "lente camera",
        "tampa traseira",
        "carcaca",
        "dobradica",
        "dc jack",
        "flat cable",
        "cabo flat",
        "teclado para",
        "tela para",
        "bateria para",
        "fonte para",
        "carregador para",
        "para iphone",
        "p iphone",
        "para galaxy",
        "para samsung",
        "para xiaomi",
        "para redmi",
        "para ps5",
        "para nintendo",
        "para airpods",
        "para jbl",
        "para air fryer",
        "compativel com",
    )

    private val softAccessoryLeadingWords = setOf(
        "capa",
        "case",
        "suporte",
        "adaptador",
        "cabo",
        "carregador",
        "fonte",
        "protetor",
        "pelicula",
        "adesivo",
        "skin",
        "pulseira",
        "correia",
        "borracha",
        "almofada",
        "espuma",
        "cooler",
        "ventoinha",
        "conector",
        "flex",
        "bag",
        "chaveiro",
        "manual",
        "controle",
        "filtro",
        "escova",
        "cesto",
        "forma",
        "papel",
    )

    // Universal replacement-part / accessory leading words blocked on ANY non-hardware product search
    // (unless the user explicitly typed that word in their search query).
    private val universalPartLeadingWords = setOf(
        "suporte", "pistao", "haste", "rodinha", "rodizio", "capa", "capinha", "pelicula",
        "peca", "pecas", "reposicao", "refil", "filtro", "torneira", "mangueira",
        "vedacao", "borracha", "adaptador", "conector", "cabo", "controle", "alca",
        "estrela", "almofada", "adesivo", "parafuso", "parafusos", "protetor", "bolsa",
        "estojo", "case", "kit",
    )

    private val universalPartPhrases = setOf(
        "peca reposicao", "pecas reposicao", "peca de reposicao", "pecas de reposicao",
        "compativel com", "suporte para", "capa para", "refil para", "filtro para",
        "torneira para", "pistao universal", "pistao a gas", "pistao para",
        "haste para", "suporte haste", "rodinha para", "rodizio para",
        "para encosto", "para cadeira", "para bebedouro", "para purificador",
        "p cadeira", "p bebedouro", "p purificador", "kit reparo",
    )

    private val stopWords = setOf(
        "de", "da", "do", "das", "dos", "para", "pra", "com", "sem", "em", "na", "no",
        "e", "ou", "a", "o", "as", "os", "um", "uma", "por", "oferta", "promocao", "barato",
    )

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(Locale.forLanguageTag("pt-BR")), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Builds progressively shorter core search queries for stores like AliExpress or Shopee
     * when a long multi-word Portuguese query returns 0 items or triggers backend error [10000].
     * Example: "Bebedouro agua gelada" -> ["bebedouro agua", "bebedouro"]
     */
    fun buildSimplifiedQueries(intent: SearchIntent): List<String> {
        val tokens = intent.normalizedQuery
            .split(" ")
            .filter { it.length >= 2 && it !in stopWords }
        if (tokens.size <= 1) return emptyList()

        val candidates = LinkedHashSet<String>()
        if (tokens.size >= 3) {
            candidates.add(tokens.take(2).joinToString(" "))
            // Also try first + last token (e.g. "bebedouro gelada")
            candidates.add("${tokens.first()} ${tokens.last()}")
        }
        // Single head noun (e.g. "bebedouro")
        val head = tokens.first()
        if (head.length >= 3) {
            candidates.add(head)
        }
        candidates.remove(intent.normalizedQuery)
        return candidates.toList()
    }

    fun buildCoreQueryWithoutSpecs(intent: SearchIntent): String? {
        val tokens = intent.normalizedQuery.split(" ").filter { it.isNotBlank() }
        val core = tokens.filterNot { specOnlyRegex.matches(it) }
        if (core.size == tokens.size || core.isEmpty()) return null
        return core.joinToString(" ")
    }

    fun buildCategoryRecoveryQuery(intent: SearchIntent): String? {
        if (intent.userWantsAccessory) return null
        val rule = categoryRules.firstOrNull { it.label == intent.detectedCategory } ?: return null
        if (!rule.applyFinishedDeviceAccessoryFilter) return null
        val prefix = rule.recoveryPrefix
        if (intent.normalizedQuery.contains(prefix)) return null
        return "$prefix ${intent.rawQuery}"
    }

    fun parse(rawQuery: String): SearchIntent {
        val cleaned = rawQuery.trim().take(120)
        val normalized = normalize(cleaned)
        val tokens = normalized.split(" ").filter { it.isNotBlank() }

        val detectedBrand = tokens.firstNotNullOfOrNull { knownBrands[it] }
            ?: knownBrands.entries.firstOrNull { (k, _) -> normalized.contains(k) }?.value

        val isPcHardware = pcHardwareKeywords.any { kw ->
            if (kw.contains(" ")) normalized.contains(kw) else tokens.contains(kw)
        }

        val userWantsAccessory = !isPcHardware && (
            deviceAccessoryPhrases.any { kw ->
                if (kw.contains(" ")) normalized.contains(kw) else tokens.contains(kw)
            } || softAccessoryLeadingWords.any { tokens.contains(it) }
        )

        val matchedCategory = categoryRules.firstOrNull { rule ->
            rule.keywords.any { kw ->
                if (kw.contains(" ")) normalized.contains(kw) else tokens.contains(kw)
            }
        }

        val modelTokens = tokens.filter { token ->
            token.length >= 2 &&
                token !in stopWords &&
                (token.any { it.isDigit() } || token.lowercase() != detectedBrand?.lowercase())
        }

        val minPrice = if (userWantsAccessory || isPcHardware) {
            null
        } else {
            val baseMin = matchedCategory?.minMainItemPriceBrl
            when {
                normalized.contains("iphone") && tokens.any { it.toIntOrNull() in 11..17 } -> 1200.0
                normalized.contains("macbook") -> 2500.0
                normalized.contains("notebook") || normalized.contains("laptop") -> 850.0
                normalized.contains("ps5") || normalized.contains("playstation 5") -> 1800.0
                normalized.contains("galaxy s2") -> 1100.0
                normalized.contains("boombox") -> 450.0
                normalized.contains("smart tv") -> 600.0
                else -> baseMin
            }
        }

        return SearchIntent(
            rawQuery = cleaned,
            normalizedQuery = normalized,
            detectedBrand = detectedBrand,
            modelTokens = modelTokens,
            detectedCategory = if (userWantsAccessory) "Acessórios" else matchedCategory?.label,
            userWantsAccessory = userWantsAccessory,
            estimatedMinMainItemPrice = minPrice,
        )
    }

    fun evaluateAndScore(
        offer: ProductOffer,
        intent: SearchIntent,
        smartFilterEnabled: Boolean,
    ): ProductOffer? {
        val normTitle = normalize(offer.title)
        if (normTitle.isBlank()) return null

        val titleWordList = normTitle.split(" ").filter { it.isNotBlank() }
        val titleTokens = titleWordList.toSet()
        val queryTokens = intent.normalizedQuery.split(" ").filter { it.isNotBlank() }

        val categoryRule = categoryRules.firstOrNull { it.label == intent.detectedCategory }
        val shouldApplyDeviceAccessoryFilter = smartFilterEnabled &&
            !intent.userWantsAccessory &&
            categoryRule?.applyFinishedDeviceAccessoryFilter == true

        val minFloor = intent.estimatedMinMainItemPrice
        val hasKnownPrice = !offer.priceUnavailable && offer.priceBrl > 0.0
        val isFullPricedMainItem = hasKnownPrice && minFloor != null && offer.priceBrl >= minFloor

        if (shouldApplyDeviceAccessoryFilter) {
            // 1. Price floor sanity check (only when price is known)
            if (hasKnownPrice && minFloor != null && offer.priceBrl < minFloor) {
                return null
            }

            // 2. Device spare-part & case phrases
            val hasHardPhrase = deviceAccessoryPhrases.any { kw ->
                if (kw.contains(" ")) normTitle.contains(kw) else titleTokens.contains(kw)
            }
            if (hasHardPhrase) {
                val startsWithHard = titleWordList.take(3).any {
                    it in softAccessoryLeadingWords || it == "capinha" || it == "pelicula" || it == "kit"
                }
                if (!isFullPricedMainItem || startsWithHard || normTitle.contains("para ") ||
                    normTitle.contains("compativel com") || normTitle.contains("placa mae") ||
                    normTitle.contains("tela lcd")
                ) {
                    return null
                }
            }

            // 3. Soft accessory words at the start of the title
            val startsWithSoftAccessory = titleWordList.take(3).any { it in softAccessoryLeadingWords }
            if (startsWithSoftAccessory) return null
            if (!isFullPricedMainItem && !offer.priceUnavailable) {
                val hasAnySoft = softAccessoryLeadingWords.any { it in titleTokens }
                if (hasAnySoft) return null
            }

            // 4. Cross-category conflict check (e.g., pen drive in smartphone search)
            val conflicts = categoryRule.conflictingKeywords.any { bad ->
                if (bad.contains(" ")) normTitle.contains(bad) else titleTokens.contains(bad)
            }
            if (conflicts) return null

            // 5. Enforce primary product anchor OR brand+model match
            val queryAnchors = queryTokens.filter { it in primaryProductAnchors }
            if (queryAnchors.isNotEmpty()) {
                val hasAnchor = queryAnchors.any { anchor ->
                    titleTokens.contains(anchor) || normTitle.contains(anchor)
                }
                val brandMatched = intent.detectedBrand?.let { normTitle.contains(normalize(it)) } == true
                val modelDigitMatched = intent.modelTokens.any { it.any(Char::isDigit) && normTitle.contains(it) }
                if (!hasAnchor && !(brandMatched && modelDigitMatched)) return null
            }
        } else if (smartFilterEnabled && !intent.userWantsAccessory) {
            if (normTitle.contains("caixa vazia")) return null

            // For PC hardware searches (e.g. "x99"), filter out tiny mounting brackets/screws/backplates
            // unless the user specifically typed words like "suporte", "bracket", "parafuso", etc.
            if (intent.detectedCategory == "Hardware e PC") {
                val userAskedTinyPart = hardwareTinyLeadingWords.any { it in queryTokens }
                if (!userAskedTinyPart) {
                    val isCoreMotherboardOrKit = normTitle.contains("placa mae") ||
                        normTitle.contains("motherboard") ||
                        normTitle.contains("kit x") ||
                        normTitle.contains("kit xeon") ||
                        normTitle.contains("processador")
                    val startsWithTinyPart = titleWordList.take(2).any { it in hardwareTinyLeadingWords }
                    val hasTinyPhrase = hardwareTinyAccessoryPhrases.any { normTitle.contains(it) }
                    if (!isCoreMotherboardOrKit && (startsWithTinyPart || hasTinyPhrase)) {
                        return null
                    }
                }
            } else {
                // Universal spare-part / accessory shield for ANY general product search
                // (e.g. "cadeira gamer", "bebedouro agua gelada", etc.):
                val userAskedPart = universalPartLeadingWords.any { it in queryTokens }
                if (!userAskedPart) {
                    val startsWithPart = titleWordList.take(2).any { it in universalPartLeadingWords && it != "kit" }
                    val hasPartPhrase = universalPartPhrases.any { normTitle.contains(it) }
                    val hasForTargetPattern = queryTokens.any { qt ->
                        qt.length >= 4 && (normTitle.contains("para $qt") || normTitle.contains("p $qt"))
                    }
                    if (startsWithPart || hasPartPhrase || hasForTargetPattern) {
                        return null
                    }
                }
            }
        }

        var score = 45

        val brand = intent.detectedBrand
        if (brand != null) {
            val normBrand = normalize(brand)
            val queryHasAnchorMatched = queryTokens.any { it in primaryProductAnchors && normTitle.contains(it) }
            if (normTitle.contains(normBrand) || queryHasAnchorMatched) {
                score += 22
            } else if (shouldApplyDeviceAccessoryFilter) {
                return null
            } else {
                score -= 10
            }
        }

        val meaningfulTokens = intent.modelTokens.filterNot { specOnlyRegex.matches(it) }
            .ifEmpty { intent.modelTokens }
            .ifEmpty { queryTokens.filter { it.length >= 2 && it !in stopWords } }

        if (meaningfulTokens.isNotEmpty()) {
            val matchedCount = meaningfulTokens.count { token ->
                titleTokens.contains(token) || normTitle.contains(token)
            }
            val ratio = matchedCount.toDouble() / meaningfulTokens.size.toDouble()
            score += (ratio * 35.0).toInt()

            if (smartFilterEnabled) {
                val minRequiredRatio = if (meaningfulTokens.size == 1) 1.0 else 0.45
                if (ratio < minRequiredRatio) return null
            }
        }

        if (intent.detectedCategory == "Hardware e PC") {
            val isCoreHardware = hardwareCoreProductPhrases.any { phrase ->
                if (phrase.contains(" ")) normTitle.contains(phrase) else titleTokens.contains(phrase)
            }
            if (isCoreHardware) score += 12
        }

        val specTokens = queryTokens.filter { specOnlyRegex.matches(it) }
        if (specTokens.isNotEmpty() && specTokens.any { normTitle.contains(it) }) {
            score += 8
        }

        if (intent.normalizedQuery.length >= 3 && normTitle.contains(intent.normalizedQuery)) {
            score += 14
        }

        if (offer.freeShipping) score += 3
        if ((offer.soldCount ?: 0) >= 50) score += 4
        if ((offer.rating ?: 0.0) >= 4.5) score += 3

        val finalScore = score.coerceIn(10, 100)
        val matchLevel = when {
            finalScore >= 80 -> MatchLevel.HIGH
            finalScore >= 58 -> MatchLevel.GOOD
            else -> MatchLevel.COMPATIBLE
        }

        return offer.copy(
            matchScore = finalScore,
            matchLevel = matchLevel,
            categoryHint = intent.detectedCategory,
        )
    }
}
