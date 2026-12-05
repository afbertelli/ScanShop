package com.example.domain.logic

enum class AutocompleteSource {
    CORRECTION,
    RECENT,
    TRENDING,
    CATALOG,
}

data class AutocompleteSuggestion(
    val query: String,
    val source: AutocompleteSource,
)

/**
 * Zero-network instant local autocomplete combining recent searches, live trends,
 * canonical typo fixes, and a curated high-demand Brazilian catalog.
 */
object SearchAutocompleteEngine {

    private val curatedCatalog: List<String> = listOf(
        // Smartphones
        "iPhone 15 128GB",
        "iPhone 15 256GB",
        "iPhone 16",
        "Samsung Galaxy S24",
        "Samsung Galaxy S24 Ultra",
        "Samsung Galaxy A55",
        "Xiaomi Redmi Note 13",
        "Xiaomi Poco X6 Pro",
        "Motorola Moto G54",
        "Motorola Edge 50",
        "Celular 128GB",
        // TVs & Streaming
        "Smart TV 32",
        "Smart TV 43 Full HD",
        "Smart TV 50 4K",
        "Smart TV 55 4K",
        "Smart TV Samsung 50",
        "Smart TV LG 50 4K",
        "TV Box 4K",
        "Fire TV Stick",
        "Chromecast",
        "Projetor 4K",
        "Soundbar JBL",
        // Notebooks & Informática
        "Notebook i5 16GB",
        "Notebook Gamer",
        "MacBook Air",
        "Tablet Samsung Galaxy Tab",
        "iPad",
        "Monitor Gamer 144Hz",
        "Impressora Multifuncional Epson",
        "Kindle",
        // Hardware & PC
        "Kit Xeon X99",
        "Placa Mãe B550",
        "Placa de Vídeo RTX 4060",
        "Processador Ryzen 5",
        "SSD NVMe 1TB",
        "Memória RAM 16GB DDR4",
        "HD Externo 1TB",
        "Teclado Mecânico Gamer",
        "Mouse Gamer Logitech",
        "Headset Gamer HyperX",
        "Roteador Wi-Fi 6 TP-Link",
        "Power Bank 20000mAh",
        // Áudio & Wearables
        "Fone Bluetooth",
        "Fone Bluetooth JBL",
        "Fone Bluetooth QCY",
        "AirPods",
        "Caixa de Som JBL",
        "JBL Boombox",
        "Echo Dot Alexa",
        "Microfone Condensador USB",
        "Smartwatch Amazfit",
        "Apple Watch",
        "Galaxy Watch",
        "Mi Band",
        // Games
        "PlayStation 5",
        "Nintendo Switch OLED",
        "Xbox Series S",
        "Steam Deck",
        // Casa, Cozinha & Eletros
        "Air Fryer 5L",
        "Air Fryer Mondial",
        "Air Fryer 220v",
        "Geladeira Frost Free",
        "Máquina de Lavar",
        "Lava e Seca",
        "Micro-ondas",
        "Ar Condicionado Split",
        "Robô Aspirador",
        "Aspirador Vertical",
        "Cafeteira Expresso",
        "Cafeteira Nespresso",
        "Liquidificador",
        "Bebedouro Água Gelada",
        "Purificador de Água",
        "Ventilador",
        "Fechadura Digital",
        "Câmera de Segurança Wi-Fi",
        // Móveis, Ferramentas & Esportes
        "Cadeira Gamer",
        "Cadeira Ergonômica Escritório",
        "Escrivaninha",
        "Parafusadeira Bosch",
        "Parafusadeira Makita",
        "Furadeira Impacto",
        "Esmerilhadeira",
        "Bicicleta Aro 29",
        "Tênis Corrida",
        "Garrafa Térmica Stanley",
    )

    private val normalizedCatalog: List<Pair<String, String>> = curatedCatalog.map { label ->
        label to IntentParser.normalize(label)
    }

    fun suggest(
        rawInput: String,
        recentSearches: List<String>,
        liveTrends: List<String>,
        maxResults: Int = 6,
    ): List<AutocompleteSuggestion> {
        val trimmed = rawInput.trim()
        if (trimmed.length < 2) return emptyList()

        val normInput = IntentParser.normalize(trimmed)
        if (normInput.length < 2) return emptyList()

        val canonicalInput = IntentParser.canonicalizeQuery(normInput, applyFuzzyCorrection = true)
        val inputTokens = canonicalInput.split(" ").filter { it.isNotBlank() }
        val stemmedInputTokens = inputTokens.map { IntentParser.stemPortugueseWord(it) }

        val results = mutableListOf<AutocompleteSuggestion>()
        val seenKeys = HashSet<String>()

        fun tryAdd(label: String, source: AutocompleteSource) {
            if (results.size >= maxResults) return
            val key = IntentParser.normalize(label)
            if (key.isBlank() || key in seenKeys) return
            // Skip repeating the exact string the user already typed unless it's a correction
            if (source != AutocompleteSource.CORRECTION && key == normInput) return
            seenKeys.add(key)
            results.add(AutocompleteSuggestion(query = label, source = source))
        }

        // 1. Instant canonical / typo fix suggestion (e.g. "smartv" -> "smart tv", "airfyer" -> "air fryer")
        if (canonicalInput != normInput && canonicalInput.isNotBlank()) {
            tryAdd(canonicalInput, AutocompleteSource.CORRECTION)
        }

        // 2. Recent searches matching prefix first, then contains
        addRankedMatches(
            candidates = recentSearches.map { it to IntentParser.normalize(it) },
            normInput = normInput,
            canonicalInput = canonicalInput,
            inputTokens = inputTokens,
            stemmedInputTokens = stemmedInputTokens,
            source = AutocompleteSource.RECENT,
            onMatch = ::tryAdd,
        )

        // 3. Live trends matching prefix first, then contains
        addRankedMatches(
            candidates = liveTrends.map { it to IntentParser.normalize(it) },
            normInput = normInput,
            canonicalInput = canonicalInput,
            inputTokens = inputTokens,
            stemmedInputTokens = stemmedInputTokens,
            source = AutocompleteSource.TRENDING,
            onMatch = ::tryAdd,
        )

        // 4. Curated catalog matches
        addRankedMatches(
            candidates = normalizedCatalog,
            normInput = normInput,
            canonicalInput = canonicalInput,
            inputTokens = inputTokens,
            stemmedInputTokens = stemmedInputTokens,
            source = AutocompleteSource.CATALOG,
            onMatch = ::tryAdd,
        )

        return results
    }

    private fun addRankedMatches(
        candidates: List<Pair<String, String>>,
        normInput: String,
        canonicalInput: String,
        inputTokens: List<String>,
        stemmedInputTokens: List<String>,
        source: AutocompleteSource,
        onMatch: (String, AutocompleteSource) -> Unit,
    ) {
        val scored = candidates.mapNotNull { (label, normLabel) ->
            val rank = matchRank(
                normLabel = normLabel,
                normInput = normInput,
                canonicalInput = canonicalInput,
                inputTokens = inputTokens,
                stemmedInputTokens = stemmedInputTokens,
            )
            if (rank > 0) label to rank else null
        }.sortedByDescending { it.second }

        for ((label, _) in scored) {
            onMatch(label, source)
        }
    }

    private fun matchRank(
        normLabel: String,
        normInput: String,
        canonicalInput: String,
        inputTokens: List<String>,
        stemmedInputTokens: List<String>,
    ): Int {
        if (normLabel.startsWith(canonicalInput) || normLabel.startsWith(normInput)) return 100

        val compactLabel = normLabel.replace(" ", "")
        val compactInput = normInput.replace(" ", "")
        if (compactInput.length >= 3 && compactLabel.startsWith(compactInput)) return 92

        if (normLabel.contains(" $canonicalInput") || normLabel.contains(" $normInput")) return 85
        if (normLabel.contains(canonicalInput) || normLabel.contains(normInput)) return 70
        if (compactInput.length >= 4 && compactLabel.contains(compactInput)) return 65

        if (inputTokens.isEmpty()) return 0
        val labelWords = normLabel.split(" ").filter { it.isNotBlank() }
        val stemmedLabelWords = labelWords.map { IntentParser.stemPortugueseWord(it) }

        val allTokensMatch = inputTokens.indices.all { idx ->
            val rawTok = inputTokens[idx]
            val stemTok = stemmedInputTokens[idx]
            labelWords.any { it.startsWith(rawTok) } ||
                stemmedLabelWords.any { it.startsWith(stemTok) }
        }
        return if (allTokensMatch) 60 else 0
    }
}
