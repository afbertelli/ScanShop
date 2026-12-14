package com.example.domain.logic

import com.example.domain.model.MatchLevel
import com.example.domain.model.ProductOffer
import com.example.domain.model.SearchIntent
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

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
        "realme" to "Realme",
        "infinix" to "Infinix",
        "honor" to "Honor",
        "sony" to "Sony",
        "playstation" to "Sony",
        "ps5" to "Sony",
        "ps4" to "Sony",
        "jbl" to "JBL",
        "lg" to "LG",
        "tcl" to "TCL",
        "aoc" to "AOC",
        "hisense" to "Hisense",
        "semp" to "Semp",
        "toshiba" to "Toshiba",
        "aiwa" to "Aiwa",
        "philips" to "Philips",
        "philco" to "Philco",
        "britania" to "Britânia",
        "mondial" to "Mondial",
        "arno" to "Arno",
        "electrolux" to "Electrolux",
        "brastemp" to "Brastemp",
        "consul" to "Consul",
        "midea" to "Midea",
        "dell" to "Dell",
        "lenovo" to "Lenovo",
        "asus" to "ASUS",
        "acer" to "Acer",
        "hp" to "HP",
        "positivo" to "Positivo",
        "vaio" to "VAIO",
        "nintendo" to "Nintendo",
        "xbox" to "Microsoft",
        "logitech" to "Logitech",
        "razer" to "Razer",
        "corsair" to "Corsair",
        "hyperx" to "HyperX",
        "redragon" to "Redragon",
        "garmin" to "Garmin",
        "amazfit" to "Amazfit",
        "huawei" to "Huawei",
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
        "sandisk" to "SanDisk",
        "bose" to "Bose",
        "anker" to "Anker",
        "qcy" to "QCY",
        "edifier" to "Edifier",
        "wap" to "WAP",
        "oster" to "Oster",
        "nespresso" to "Nespresso",
        "tramontina" to "Tramontina",
        "colormaq" to "Colormaq",
        "ibbl" to "IBBL",
        "epson" to "Epson",
        "canon" to "Canon",
        "tp-link" to "TP-Link",
        "tplink" to "TP-Link",
    )

    /**
     * Canonicalizes glued compound words, dropped letters, glued model numbers, and common
     * Brazilian Portuguese electronics/appliance typos BEFORE querying stores and scoring titles.
     * Example: "smartv" -> "smart tv", "airfryer" -> "air fryer", "notbook" -> "notebook", "iphone15" -> "iphone 15".
     */
    private val canonicalQueryPatterns: List<Pair<Regex, String>> = listOf(
        // TV & Video
        Regex("\\b(smartv|smarttv|smattv|smar\\s+tv|tvsmart|tv\\s+smart)\\b") to "smart tv",
        Regex("\\b(tvbox|boxtv|box\\s+tv)\\b") to "tv box",
        Regex("\\b(firestick|fire\\s+stick|firetv)\\b") to "fire tv stick",
        Regex("\\b(mibox)\\b") to "mi box",
        Regex("\\b(chromcast|cromecast|cromecaste)\\b") to "chromecast",
        Regex("\\b(sound\\s+bar|soudbar|soud\\s+bar)\\b") to "soundbar",
        Regex("\\b(hometheater)\\b") to "home theater",
        // Mobile & Tablets (including glued brand+model)
        Regex("\\b(smartfone|smarthphone|smarphone)\\b") to "smartphone",
        Regex("\\b(cell|cel)\\b") to "celular",
        Regex("\\b(ifone|ipone|iphne|iphon)\\b") to "iphone",
        Regex("\\biphone(\\d{1,2})\\b") to "iphone $1",
        Regex("\\b(sansung|samsumg|samsug|samgung)\\b") to "samsung",
        Regex("\\b(xaomi|xiami|xiomi|shaomi)\\b") to "xiaomi",
        Regex("\\b(galax)\\b") to "galaxy",
        Regex("\\bgalaxy([aszm]\\d{1,2})\\b") to "galaxy $1",
        Regex("\\b(galaxytab)\\b") to "galaxy tab",
        Regex("\\bmotog(\\d{1,2})\\b") to "moto g$1",
        Regex("\\b(motog)\\b") to "moto g",
        Regex("\\b(redminote)\\b") to "redmi note",
        Regex("\\bpoco([xfmc]\\d{1,2})\\b") to "poco $1",
        Regex("\\b(mipad)\\b") to "mi pad",
        Regex("\\b(redmipad)\\b") to "redmi pad",
        // Computing & Hardware
        Regex("\\b(notbook|notebock|notebok|notebuk|notbuk|lap\\s+top)\\b") to "notebook",
        Regex("\\b(mac\\s+book|mackbook|macbok)\\b") to "macbook",
        Regex("\\b(placamae)\\b") to "placa mae",
        Regex("\\b(placadevideo)\\b") to "placa de video",
        Regex("\\b(memoriaram)\\b") to "memoria ram",
        Regex("\\b(hdexterno)\\b") to "hd externo",
        Regex("\\b(ssdexterno)\\b") to "ssd externo",
        Regex("\\b(pendrive)\\b") to "pen drive",
        Regex("\\b(watercooler)\\b") to "water cooler",
        Regex("\\b(aircooler)\\b") to "air cooler",
        Regex("\\b(fonteatx)\\b") to "fonte atx",
        Regex("\\b(gabinetegamer)\\b") to "gabinete gamer",
        Regex("\\b(pcgamer)\\b") to "pc gamer",
        Regex("\\b(monitorgamer)\\b") to "monitor gamer",
        Regex("\\b(notebookgamer)\\b") to "notebook gamer",
        Regex("\\b(tecladogamer)\\b") to "teclado gamer",
        Regex("\\b(mousegamer)\\b") to "mouse gamer",
        Regex("\\b(headsetgamer)\\b") to "headset gamer",
        Regex("\\b(powerbank)\\b") to "power bank",
        Regex("\\b(nobreak)\\b") to "no break",
        Regex("\\b(ringlight)\\b") to "ring light",
        Regex("\\b(web\\s+cam)\\b") to "webcam",
        Regex("\\brtx(\\d{4})\\b") to "rtx $1",
        Regex("\\bgtx(\\d{4})\\b") to "gtx $1",
        Regex("\\brx(\\d{4})\\b") to "rx $1",
        Regex("\\bryzen(\\d)\\b") to "ryzen $1",
        Regex("\\bcorei(\\d)\\b") to "core i$1",
        // Audio & Wearables
        Regex("\\b(fonedeouvido)\\b") to "fone de ouvido",
        Regex("\\b(fonebluetooth|fonebluetoth|foneblutooth)\\b") to "fone bluetooth",
        Regex("\\b(bluetoth|blutooth|blutuf)\\b") to "bluetooth",
        Regex("\\b(caixadesom|caixinhadesom|caixinha\\s+de\\s+som)\\b") to "caixa de som",
        Regex("\\b(echodot)\\b") to "echo dot",
        Regex("\\b(smart\\s+watch|smartwach|smartwatc|smarwatch)\\b") to "smartwatch",
        Regex("\\b(applewatch)\\b") to "apple watch",
        Regex("\\b(galaxywatch)\\b") to "galaxy watch",
        Regex("\\b(redmiwatch)\\b") to "redmi watch",
        Regex("\\b(huaweiwatch)\\b") to "huawei watch",
        Regex("\\b(miband)\\b") to "mi band",
        Regex("\\b(airpod)\\b") to "airpods",
        Regex("\\b(hedset)\\b") to "headset",
        Regex("\\b(hedphone)\\b") to "headphone",
        // Games
        Regex("\\b(videogame)\\b") to "video game",
        Regex("\\b(play5|play\\s+5|playstation5)\\b") to "playstation 5",
        Regex("\\b(play4|play\\s+4|playstation4)\\b") to "playstation 4",
        Regex("\\b(nintendoswitch)\\b") to "nintendo switch",
        Regex("\\b(xboxseries)\\b") to "xbox series",
        Regex("\\b(steamdeck)\\b") to "steam deck",
        Regex("\\b(rogally)\\b") to "rog ally",
        // Appliances, Smart Home & Furniture
        Regex("\\b(airfryer|airfyer|airfraier|airfreyer|air\\s+frier|air\\s+fyer)\\b") to "air fryer",
        Regex("\\b(microondas)\\b") to "micro ondas",
        Regex("\\b(arcondicionado)\\b") to "ar condicionado",
        Regex("\\b(lavaseca|lava\\s+seca)\\b") to "lava e seca",
        Regex("\\b(maquinadelavar)\\b") to "maquina de lavar",
        Regex("\\b(roboaspirador)\\b") to "robo aspirador",
        Regex("\\b(aspiradorvertical)\\b") to "aspirador vertical",
        Regex("\\b(fornoeletrico)\\b") to "forno eletrico",
        Regex("\\b(fechaduradigital)\\b") to "fechadura digital",
        Regex("\\b(cameraseguranca)\\b") to "camera seguranca",
        Regex("\\b(secadordecabelo)\\b") to "secador de cabelo",
        Regex("\\b(ferrodepassar)\\b") to "ferro de passar",
        Regex("\\b(cadeiragamer)\\b") to "cadeira gamer",
        Regex("\\b(mesagamer)\\b") to "mesa gamer",
    )

    // Curated dictionary for safe 1-to-2-char fuzzy typo correction (same first letter, length >= 5)
    private val fuzzyDictionary: Set<String> = setOf(
        // Major brands
        "samsung", "motorola", "xiaomi", "iphone", "apple", "macbook", "airpods",
        "electrolux", "brastemp", "consul", "mondial", "philco", "philips", "britania",
        "hisense", "toshiba", "midea", "lenovo", "positvo", "playstation", "nintendo",
        "logitech", "corsair", "redragon", "hyperx", "kingston", "sandisk", "garmin",
        "amazfit", "huawei", "realme", "infinix", "edifier", "nespresso", "tramontina",
        "makita", "bosch", "dewalt", "stanley", "epson", "canon", "gigabyte", "asrock",
        // High-frequency products
        "notebook", "smartphone", "celular", "smartwatch", "televisao", "televisor",
        "geladeira", "refrigerador", "fritadeira", "liquidificador", "cafeteira",
        "aspirador", "ventilador", "climatizador", "umidificador", "parafusadeira",
        "furadeira", "esmerilhadeira", "bebedouro", "purificador", "impressora",
        "multifuncional", "projetor", "soundbar", "headphone", "headset", "bluetooth",
        "roteador", "processador", "gabinete", "bicicleta", "chromecast", "lavadora",
        "microfone", "sanduicheira", "batedeira", "fechadura", "cadeira", "escrivaninha",
        "monitor", "tablet", "teclado", "boombox", "motherboard", "compressor",
    ) - "positvo" + "positivo"

    private val fuzzyByFirstChar: Map<Char, List<String>> = fuzzyDictionary.groupBy { it.first() }

    /**
     * Directional semantic expansions: generic search terms expand to synonyms and popular
     * equivalents (including English catalog titles for AliExpress), while specific brands/models
     * ("iphone", "macbook", "xbox") NEVER expand to competing brands.
     */
    private val unitExpansions: Map<String, Set<String>> = mapOf(
        "smart tv" to setOf(
            "smart tv", "smarttv", "smartv", "televisao", "televisor",
            "android tv", "google tv", "roku tv", "tv led", "tv 4k",
            "tv qled", "tv oled", "tv uhd", "tv full hd", "tv hd", "tv",
        ),
        "televisao" to setOf("televisao", "televisor", "smart tv", "tv led", "tv 4k", "tv"),
        "televisor" to setOf("televisor", "televisao", "smart tv", "tv led", "tv 4k", "tv"),
        "tv" to setOf("tv", "smart tv", "televisao", "televisor", "qled", "oled"),
        "celular" to setOf("celular", "smartphone", "iphone", "galaxy", "redmi", "poco", "motorola", "moto", "realme", "infinix", "honor"),
        "smartphone" to setOf("smartphone", "celular", "iphone", "galaxy", "redmi", "poco", "motorola", "moto", "realme", "infinix", "honor"),
        "notebook" to setOf("notebook", "laptop", "macbook", "chromebook", "ultrabook"),
        "laptop" to setOf("laptop", "notebook", "macbook", "chromebook", "ultrabook"),
        "fone" to setOf("fone", "fones", "fone de ouvido", "headphone", "headset", "earbuds", "earphone", "tws", "airpods", "auricular"),
        "fone de ouvido" to setOf("fone de ouvido", "fone", "fones", "headphone", "headset", "earbuds", "earphone", "tws", "airpods", "auricular"),
        "headset" to setOf("headset", "headphone", "fone", "fone gamer"),
        "headphone" to setOf("headphone", "headset", "fone", "fone bluetooth"),
        "earbuds" to setOf("earbuds", "earphone", "tws", "fone bluetooth", "fone"),
        "air fryer" to setOf("air fryer", "airfryer", "fritadeira"),
        "fritadeira" to setOf("fritadeira", "air fryer", "airfryer"),
        "smartwatch" to setOf("smartwatch", "smart watch", "relogio inteligente", "mi band", "galaxy watch", "apple watch", "redmi watch", "watch"),
        "relogio" to setOf("relogio", "smartwatch", "watch"),
        "caixa de som" to setOf("caixa de som", "speaker", "bluetooth speaker", "boombox", "soundbar"),
        "power bank" to setOf("power bank", "powerbank", "carregador portatil"),
        "carregador portatil" to setOf("carregador portatil", "power bank", "powerbank"),
        "pen drive" to setOf("pen drive", "pendrive", "flash drive", "usb drive"),
        "tv box" to setOf("tv box", "tvbox", "box tv", "android box", "streaming box", "fire tv", "chromecast", "mi box", "roku"),
        "fire tv" to setOf("fire tv", "fire tv stick", "fire stick"),
        "micro ondas" to setOf("micro ondas", "microondas", "microwave"),
        "geladeira" to setOf("geladeira", "refrigerador", "fridge"),
        "refrigerador" to setOf("refrigerador", "geladeira"),
        "lavadora" to setOf("lavadora", "maquina de lavar", "lava e seca"),
        "maquina de lavar" to setOf("maquina de lavar", "lavadora", "lava e seca"),
        "lava e seca" to setOf("lava e seca", "lavadora", "maquina de lavar"),
        "bebedouro" to setOf("bebedouro", "purificador", "water dispenser"),
        "purificador" to setOf("purificador", "bebedouro", "water purifier"),
        "ps5" to setOf("ps5", "playstation 5"),
        "playstation 5" to setOf("playstation 5", "ps5"),
        "ps4" to setOf("ps4", "playstation 4"),
        "playstation 4" to setOf("playstation 4", "ps4"),
        "video game" to setOf("video game", "videogame", "console", "playstation", "xbox", "nintendo"),
        "console" to setOf("console", "video game", "videogame", "playstation", "xbox", "nintendo"),
        "placa mae" to setOf("placa mae", "motherboard", "mainboard"),
        "motherboard" to setOf("motherboard", "placa mae"),
        "placa de video" to setOf("placa de video", "gpu", "graphics card", "rtx", "gtx", "rx"),
        "projetor" to setOf("projetor", "projector", "datashow"),
        "aspirador" to setOf("aspirador", "robo aspirador", "aspirador vertical", "vacuum", "vacuum cleaner"),
        "robo aspirador" to setOf("robo aspirador", "aspirador robo", "robot vacuum", "aspirador"),
        "aspirador vertical" to setOf("aspirador vertical", "cordless vacuum", "stick vacuum", "aspirador"),
        "impressora" to setOf("impressora", "multifuncional", "printer"),
        "ar condicionado" to setOf("ar condicionado", "split", "climatizador", "air conditioner"),
        "parafusadeira" to setOf("parafusadeira", "furadeira", "cordless drill", "electric drill", "drill"),
        "furadeira" to setOf("furadeira", "parafusadeira", "electric drill", "cordless drill", "drill"),
        "fechadura digital" to setOf("fechadura digital", "fechadura eletronica", "smart lock", "smart door lock"),
        "camera seguranca" to setOf("camera seguranca", "camera ip", "camera wifi", "security camera"),
        "cadeira gamer" to setOf("cadeira gamer", "gaming chair", "cadeira"),
        "teclado" to setOf("teclado", "keyboard"),
        "mouse" to setOf("mouse", "gaming mouse"),
        "microfone" to setOf("microfone", "microphone", "condenser mic"),
        "cafeteira" to setOf("cafeteira", "coffee maker", "espresso"),
        "liquidificador" to setOf("liquidificador", "blender"),
    )

    // English equivalent fallback queries used ONLY for AliExpress when PT yields < 4 scored items
    private val aliExpressEnglishMap: List<Pair<String, List<String>>> = listOf(
        "smart tv" to listOf("android smart tv", "portable smart tv"),
        "tv box" to listOf("android tv box 4k"),
        "caixa de som" to listOf("bluetooth speaker"),
        "fone bluetooth" to listOf("tws bluetooth earbuds", "wireless headphones"),
        "fone de ouvido" to listOf("bluetooth earbuds", "wireless headphones"),
        "parafusadeira" to listOf("cordless electric drill"),
        "furadeira" to listOf("cordless drill brushless"),
        "robo aspirador" to listOf("robot vacuum cleaner"),
        "aspirador vertical" to listOf("cordless stick vacuum"),
        "bebedouro" to listOf("electric water dispenser"),
        "purificador" to listOf("water purifier filter"),
        "fechadura digital" to listOf("smart fingerprint door lock"),
        "camera seguranca" to listOf("wifi security camera"),
        "cadeira gamer" to listOf("ergonomic gaming chair"),
        "placa mae" to listOf("motherboard"),
        "placa de video" to listOf("graphics card gpu"),
        "carregador portatil" to listOf("power bank fast charge"),
        "projetor" to listOf("4k android projector"),
        "impressora" to listOf("mini thermal printer", "wireless printer"),
        "microfone" to listOf("usb condenser microphone"),
        "cafeteira" to listOf("espresso coffee maker"),
        "liquidificador" to listOf("portable blender"),
        "air fryer" to listOf("electric air fryer"),
        "teclado gamer" to listOf("mechanical gaming keyboard"),
        "mouse gamer" to listOf("wireless gaming mouse"),
    )

    // Multi-word semantic units treated as single tokens during matching so "smart tv"
    // doesn't fail just because a real TV title says "Televisor 43 Full HD Android TV".
    private val semanticMultiWordUnits: List<String> = listOf(
        "smart tv", "tv box", "fire tv", "mi box", "home theater",
        "air fryer", "caixa de som", "fone de ouvido", "power bank", "pen drive",
        "micro ondas", "ar condicionado", "lava e seca", "maquina de lavar",
        "robo aspirador", "aspirador vertical", "forno eletrico", "fechadura digital",
        "camera seguranca", "secador de cabelo", "ferro de passar",
        "placa mae", "placa de video", "hd externo", "ssd externo",
        "water cooler", "air cooler", "fonte atx", "no break", "ring light",
        "video game", "playstation 5", "playstation 4", "nintendo switch",
        "xbox series", "steam deck", "rog ally", "echo dot",
        "apple watch", "galaxy watch", "redmi watch", "huawei watch", "mi band",
        "galaxy tab", "mi pad", "redmi pad", "redmi note", "moto g",
        "cadeira gamer", "mesa gamer", "monitor gamer", "notebook gamer",
        "pc gamer", "teclado gamer", "mouse gamer", "headset gamer", "gabinete gamer",
    )

    private val semanticMultiWordPatterns: List<Pair<String, Regex>> = semanticMultiWordUnits.map { phrase ->
        phrase to Regex("\\b${Regex.escape(phrase)}\\b")
    }

    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val nonAlphaNumRegex = Regex("[^a-z0-9\\s]")
    private val multiSpaceRegex = Regex("\\s+")

    // Technical attributes & model/variant patterns for strict precision matching
    private val storageRegex = Regex("^\\d+(gb|tb)$")
    private val voltageRegex = Regex("^(110v|127v|220v|bivolt)$")
    private val genericTechSpecTokens = setOf(
        "4k", "8k", "2k", "5g", "4g", "3g", "wifi", "wifi6", "60hz", "75hz", "120hz", "144hz", "165hz", "240hz",
        "110v", "127v", "220v", "bivolt", "usb", "hdmi", "hdr", "hdr10", "bt", "tws", "anc",
        "hd", "fhd", "uhd", "full", "led", "lcd", "ips", "amoled",
    )
    private val strictVariantQualifiers = setOf(
        "ultra", "pro", "max", "plus", "mini", "slim", "fe", "lite", "oled", "qled", "gt", "ti", "xt", "super",
    )
    private val tvInchValues = setOf("24", "28", "32", "39", "40", "42", "43", "48", "50", "55", "58", "60", "65", "70", "75", "85")

    // Used / refurbished / defective signals
    private val hardDefectivePhrases = setOf(
        "com defeito", "defeito", "para retirada de pecas", "retirada de pecas", "retirada pecas",
        "sucata", "nao liga", "quebrado", "quebrada", "tela trincada", "display quebrado",
    )
    private val softUsedTerms = setOf(
        "usado", "usada", "seminovo", "seminova", "semi novo", "semi nova",
        "recondicionado", "recondicionada", "refurbished", "vitrine", "mostruario", "open box",
    )

    // Multi-pack, kit multiplier & wholesale detection (avoids price distortion on single-item queries)
    private val userMultiPackTokens = setOf(
        "kit", "kits", "combo", "combos", "atacado", "revenda", "lote", "lotes",
        "pack", "conjunto", "conjuntos", "jogo", "dupla", "par", "pares", "unidades", "pecas",
    )
    private val wholesaleTerms = setOf("atacado", "revenda", "lote", "caixa fechada", "preco atacado")
    private val multiUnitPackRegex = Regex(
        "\\b(?:kit|combo|conjunto|pack|lote|caixa|cx|jogo)\\s+(?:com\\s+|de\\s+|c\\s+)?(\\d{1,3})\\b",
    )
    private val explicitUnitCountRegex = Regex(
        "\\b(\\d{1,3})\\s*(?:unidades|unid|und|pecas|pcs|itens)\\b",
    )

    // Words ending in 's' that must NEVER be stripped during Portuguese singularization
    private val invariantEndingInS = setOf(
        "airpods", "asics", "philips", "asus", "windows", "xbox", "ps5", "ps4",
        "tws", "ips", "gps", "ios", "macos", "plus", "express", "wireless", "brushless",
        "series", "tenis", "onibus", "lapis", "oculos", "status", "baseus", "koss",
        "beats", "boss", "siemens", "jeans", "shorts", "giga", "celsius", "nexus", "focus",
    )

    private val primaryProductAnchors = setOf(
        "iphone", "ipad", "macbook", "airpods", "galaxy", "redmi", "poco", "smartphone", "celular",
        "playstation", "ps5", "ps4", "xbox", "nintendo", "switch",
        "notebook", "laptop", "monitor", "tablet", "impressora",
        "smartwatch", "relogio", "garmin", "amazfit",
        "boombox", "headset", "headphone", "soundbar",
        "airfryer", "fritadeira", "aspirador", "cafeteira", "geladeira", "lavadora", "microondas",
        "parafusadeira", "furadeira", "esmerilhadeira", "serra",
        "bicicleta", "esteira", "tenis", "televisao", "televisor", "projetor", "kindle", "gopro",
    )

    // PC components & hardware platforms (e.g., X99, Xeon, AM4, DDR4, B550, RTX) —
    // NEVER reject motherboards, coolers, RAM, PSUs or cables for these searches!
    private val pcHardwareKeywords = setOf(
        "x99", "x79", "b550", "b450", "a520", "b650", "h610", "b760", "z790", "am4", "am5",
        "lga", "2011", "xeon", "ryzen", "ddr4", "ddr5", "ddr3", "nvme", "ssd", "hdd",
        "placa mae", "motherboard", "placa de video", "gpu", "cpu", "processador",
        "memoria ram", "ram", "water cooler", "air cooler", "cooler", "gabinete",
        "fonte atx", "rtx", "gtx", "rx", "kit upgrade", "kit xeon", "pc gamer",
        "hd externo", "ssd externo", "pen drive", "no break", "roteador",
        "teclado", "mouse", "webcam", "ring light",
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
        val hardConflictingKeywords: Set<String> = emptySet(),
        val leadingConflictingKeywords: Set<String> = emptySet(),
        val requiredAnyKeywords: Set<String> = emptySet(),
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
            keywords = setOf(
                "iphone", "galaxy", "smartphone", "celular", "redmi", "poco",
                "moto", "motorola", "edge", "pixel", "realme", "infinix", "honor",
            ),
            minMainItemPriceBrl = 350.0,
            hardConflictingKeywords = setOf(
                "pen drive", "pendrive", "flash drive", "hub usb", "hd externo",
                "ssd externo", "ssd nvme", "camiseta", "smartwatch", "caixa de som",
            ),
            leadingConflictingKeywords = setOf(
                "cartao de memoria", "cartao sd", "micro sd", "microsd",
                "teclado", "mouse", "mochila", "tela lcd", "display frontal",
                "capinha", "pelicula", "carregador", "cabo usb", "suporte celular",
            ),
        ),
        CategoryRule(
            label = "Notebooks e Informática",
            recoveryPrefix = "notebook",
            keywords = setOf(
                "notebook", "macbook", "laptop", "chromebook", "ultrabook",
                "monitor", "monitor gamer", "tablet", "ipad", "galaxy tab",
                "mi pad", "redmi pad", "impressora", "multifuncional", "kindle",
            ),
            minMainItemPriceBrl = 180.0,
            hardConflictingKeywords = setOf(
                "pasta executiva", "mesa dobravel", "suporte notebook",
                "suporte monitor", "braco articulado", "base cooler", "pelicula",
            ),
            leadingConflictingKeywords = setOf(
                "mochila", "bolsa", "capa", "adesivo", "teclado reposicao",
                "carregador notebook", "fonte notebook", "bateria notebook",
                "cartucho", "toner", "tinta", "papel sulfite",
            ),
        ),
        CategoryRule(
            label = "Games",
            recoveryPrefix = "console",
            keywords = setOf(
                "ps5", "ps4", "playstation", "playstation 5", "playstation 4",
                "xbox", "xbox series", "nintendo", "nintendo switch", "switch",
                "steam deck", "rog ally", "console", "video game",
            ),
            minMainItemPriceBrl = 450.0,
            hardConflictingKeywords = setOf("camiseta", "caneca", "chaveiro", "poster", "luminaria", "skin"),
            leadingConflictingKeywords = setOf("adesivo", "capa", "suporte", "base carregadora", "controle", "headset"),
        ),
        // Specific TV Box / Streaming / Projector / Soundbar rule MUST come before TVs rule
        CategoryRule(
            label = "Streaming e Projeção",
            recoveryPrefix = "tv box",
            keywords = setOf(
                "tv box", "fire tv", "fire tv stick", "chromecast", "mi box",
                "apple tv", "projetor", "soundbar", "home theater",
            ),
            minMainItemPriceBrl = 85.0,
            hardConflictingKeywords = setOf("suporte parede", "painel madeira", "fonte reposicao", "tela projecao"),
            leadingConflictingKeywords = setOf("controle remoto", "suporte", "rack", "cabo hdmi", "tripe", "bolsa"),
        ),
        CategoryRule(
            label = "TVs",
            recoveryPrefix = "smart tv",
            keywords = setOf("smart tv", "televisao", "televisor", "tv", "qled", "oled"),
            minMainItemPriceBrl = 420.0,
            hardConflictingKeywords = setOf(
                "caixa de som", "speaker", "hd externo", "ssd externo", "pen drive", "pendrive",
                "tv box", "box tv", "mxq", "fire stick", "fire tv", "chromecast", "mi box",
                "transforma tv", "antena digital", "fita led",
                "barra de led", "barramento", "placa principal", "placa fonte", "placa tcon",
                "projetor", "roteador", "repetidor", "painel madeira",
                "suporte para tv", "suporte articulado", "suporte fixo", "suporte teto",
            ),
            leadingConflictingKeywords = setOf(
                "controle remoto", "suporte parede", "suporte", "rack", "painel",
                "conversor digital", "cabo hdmi", "soundbar", "antena",
            ),
            requiredAnyKeywords = setOf(
                "smart tv", "smarttv", "televisao", "televisor", "tv",
                "qled", "oled", "uhd", "android tv", "google tv", "roku",
            ),
        ),
        CategoryRule(
            label = "Áudio",
            recoveryPrefix = "fone bluetooth",
            keywords = setOf(
                "fone", "fone de ouvido", "fone bluetooth", "headset", "headphone",
                "airpods", "earbuds", "caixa de som", "boombox", "flip", "charge",
                "microfone", "jbl", "echo dot", "alexa",
            ),
            minMainItemPriceBrl = 25.0,
            hardConflictingKeywords = setOf("almofada reposicao", "espuma reposicao", "estojo vazio"),
            leadingConflictingKeywords = setOf("cabo p2", "adaptador bluetooth", "capa silicone", "case"),
        ),
        CategoryRule(
            label = "Casa e Cozinha",
            recoveryPrefix = "eletrodomestico",
            keywords = setOf(
                "air fryer", "fritadeira", "aspirador", "robo aspirador", "aspirador vertical",
                "cafeteira", "liquidificador", "batedeira", "sanduicheira", "forno eletrico",
                "panela", "micro ondas", "geladeira", "refrigerador", "frigobar", "fogao", "cooktop",
                "lavadora", "lava e seca", "maquina de lavar", "ventilador", "ar condicionado",
                "bebedouro", "purificador", "climatizador", "umidificador", "aquecedor",
                "secador de cabelo", "ferro de passar", "chapinha", "fechadura digital", "camera seguranca",
            ),
            minMainItemPriceBrl = 75.0,
            hardConflictingKeywords = setOf("cesto reposicao", "filtro reposicao", "peca reposicao"),
            leadingConflictingKeywords = setOf("forma silicone", "papel manteiga", "refil", "filtro", "capa", "controle remoto"),
        ),
        CategoryRule(
            label = "Móveis e Escritório",
            recoveryPrefix = "cadeira",
            keywords = setOf("cadeira", "cadeira gamer", "poltrona", "escrivaninha", "mesa", "mesa gamer", "sofa", "colchao"),
            minMainItemPriceBrl = 180.0,
            hardConflictingKeywords = setOf(
                "pistao", "haste", "rodinha", "rodizio", "estrela",
                "capa cadeira", "suporte encosto", "suporte haste", "braco reposicao", "kit reparo",
            ),
            leadingConflictingKeywords = setOf("almofada", "capa"),
        ),
        CategoryRule(
            label = "Ferramentas",
            recoveryPrefix = "ferramenta",
            keywords = setOf("parafusadeira", "furadeira", "serra", "esmerilhadeira", "lixadeira", "ferramentas", "compressor"),
            minMainItemPriceBrl = 60.0,
            leadingConflictingKeywords = setOf("broca", "disco corte", "bateria reposicao", "maleta vazia"),
        ),
        CategoryRule(
            label = "Relógios e Wearables",
            recoveryPrefix = "smartwatch",
            keywords = setOf(
                "smartwatch", "apple watch", "galaxy watch", "redmi watch",
                "huawei watch", "mi band", "garmin", "amazfit", "relogio",
            ),
            minMainItemPriceBrl = 55.0,
            hardConflictingKeywords = setOf("pelicula vidro", "carregador magnetico"),
            leadingConflictingKeywords = setOf("pulseira", "pelicula", "capa protetora", "case", "carregador", "cabo"),
        ),
        CategoryRule(
            label = "Energia e Acessórios",
            recoveryPrefix = "power bank",
            keywords = setOf("power bank", "carregador portatil"),
            minMainItemPriceBrl = 35.0,
            applyFinishedDeviceAccessoryFilter = false,
        ),
        CategoryRule(
            label = "Esportes",
            recoveryPrefix = "esporte",
            keywords = setOf("bicicleta", "bike", "tenis", "esteira", "halter", "mochila", "barraca", "patinete"),
            minMainItemPriceBrl = 70.0,
        ),
    )

    // Spare-part / case phrases ONLY applied when the user is searching for a finished consumer device
    private val deviceAccessoryPhrases = setOf(
        "capinha",
        "pelicula",
        "vidro temperado",
        "bumper",
        "bateria reposicao",
        "bateria compativel",
        "display frontal",
        "touch screen",
        "placa mae",
        "motherboard",
        "peca reposicao",
        "peca de reposicao",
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
        "controle para",
        "suporte para",
        "antena para",
        "pulseira para",
        "forma para",
    )

    // Target-specific "para <device>" phrases ONLY apply when the user actually searched for that device/category
    // (so "Microfone de Lapela para iPhone Android" is NOT mistakenly blocked as a phone accessory).
    private val categoryScopedTargetPhrases: List<Pair<String, (SearchIntent) -> Boolean>> = listOf(
        "para smart tv" to { it.detectedCategory == "TVs" },
        "para tv" to { it.detectedCategory == "TVs" },
        "p tv" to { it.detectedCategory == "TVs" },
        "para iphone" to { it.detectedCategory == "Smartphones" || it.normalizedQuery.contains("iphone") },
        "p iphone" to { it.detectedCategory == "Smartphones" || it.normalizedQuery.contains("iphone") },
        "para galaxy" to { it.detectedCategory == "Smartphones" || it.normalizedQuery.contains("galaxy") },
        "para samsung" to { it.detectedCategory == "Smartphones" || it.normalizedQuery.contains("samsung") },
        "para xiaomi" to { it.detectedCategory == "Smartphones" || it.normalizedQuery.contains("xiaomi") },
        "para redmi" to { it.detectedCategory == "Smartphones" || it.normalizedQuery.contains("redmi") },
        "para ps5" to { it.detectedCategory == "Games" || it.normalizedQuery.contains("ps5") },
        "para nintendo" to { it.detectedCategory == "Games" || it.normalizedQuery.contains("nintendo") },
        "para airpods" to { it.normalizedQuery.contains("airpods") },
        "para jbl" to { it.normalizedQuery.contains("jbl") },
        "para air fryer" to { it.normalizedQuery.contains("air fryer") || it.normalizedQuery.contains("fritadeira") },
        "para smartwatch" to { it.detectedCategory == "Relógios e Wearables" },
    )

    private val earbudSubjectTerms = setOf(
        "fone", "fones", "headset", "headphone", "earbuds", "earphone", "tws", "auricular",
    )

    private val softAccessoryLeadingWords = setOf(
        "capa", "case", "suporte", "adaptador", "cabo", "carregador", "fonte", "protetor",
        "pelicula", "adesivo", "skin", "pulseira", "correia", "borracha", "almofada",
        "espuma", "cooler", "ventoinha", "conector", "flex", "bag", "chaveiro", "manual",
        "controle", "filtro", "escova", "cesto", "forma", "papel", "antena", "conversor",
        "fita", "barramento", "rack", "painel",
    )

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
        return multiSpaceRegex.replace(
            nonAlphaNumRegex.replace(diacriticsRegex.replace(decomposed, ""), " "),
            " ",
        ).trim()
    }

    fun canonicalizeQuery(normalized: String, applyFuzzyCorrection: Boolean = false): String {
        var current = normalized
        for ((pattern, replacement) in canonicalQueryPatterns) {
            current = pattern.replace(current, replacement)
        }
        current = multiSpaceRegex.replace(current, " ").trim()

        if (!applyFuzzyCorrection || current.isBlank()) return current

        val correctedTokens = current.split(" ").map { token ->
            correctTypoToken(token)
        }
        return correctedTokens.joinToString(" ")
    }

    /**
     * Lightweight, safe Portuguese singularizer so plural queries ("parafusadeiras",
     * "geladeiras", "cadeiras", "fogoes", "televisores") match singular catalog titles
     * and category rules across any product category.
     */
    fun stemPortugueseWord(word: String): String {
        if (word == "tvs") return "tv"
        if (word.length < 4 || word in invariantEndingInS || word.last().isDigit()) return word
        if (!word.endsWith("s") || word.endsWith("ss") || word.endsWith("us")) return word

        return when {
            word == "portateis" -> "portatil"
            word == "moveis" -> "movel"
            word.length >= 5 && (word.endsWith("oes") || word.endsWith("aes") || word.endsWith("aos")) ->
                word.dropLast(3) + "ao"
            word.length >= 5 && word.endsWith("ais") ->
                word.dropLast(2) + "l"
            word.length >= 5 && word.endsWith("ns") ->
                word.dropLast(2) + "m"
            word.length >= 6 && (word.endsWith("res") || word.endsWith("zes") || word.endsWith("ses")) ->
                word.dropLast(2)
            word.endsWith("is") -> word
            else -> word.dropLast(1)
        }
    }

    private fun correctTypoToken(token: String): String {
        if (token.length < 5 || token.any { it.isDigit() }) return token
        if (token in fuzzyDictionary || token in knownBrands || token in stopWords) return token

        val stemmed = stemPortugueseWord(token)
        if (stemmed != token && (stemmed in fuzzyDictionary || stemmed in knownBrands)) {
            return token
        }

        val probe = if (stemmed.length >= 5) stemmed else token
        val candidates = fuzzyByFirstChar[probe.first()] ?: return token
        val maxDist = if (probe.length >= 8) 2 else 1

        var bestWord: String? = null
        var bestDist = maxDist + 1
        var tie = false

        for (candidate in candidates) {
            if (abs(candidate.length - probe.length) > 1) continue
            val d = levenshtein(probe, candidate)
            if (d <= maxDist) {
                if (d < bestDist) {
                    bestDist = d
                    bestWord = candidate
                    tie = false
                } else if (d == bestDist) {
                    tie = true
                }
            }
        }
        return if (!tie && bestWord != null) bestWord else token
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        val prev = IntArray(n + 1) { it }
        val curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost,
                )
            }
            System.arraycopy(curr, 0, prev, 0, n + 1)
        }
        return prev[n]
    }

    /**
     * Returns high-yield English equivalent queries for AliExpress when a Brazilian Portuguese
     * search yields too few real main-product listings.
     */
    fun buildAliExpressEnglishQueries(intent: SearchIntent): List<String> {
        val norm = intent.normalizedQuery
        val matches = LinkedHashSet<String>()
        for ((ptKey, enList) in aliExpressEnglishMap) {
            if (norm.contains(ptKey)) {
                matches.addAll(enList)
            }
        }
        matches.remove(norm)
        matches.remove(intent.searchQuery.lowercase())
        return matches.toList()
    }

    /**
     * Builds progressively shorter or alternative search queries when a query
     * returns 0 items, few main items, or triggers store backend errors.
     */
    fun buildSimplifiedQueries(intent: SearchIntent): List<String> {
        val base = intent.normalizedQuery.ifBlank { normalize(intent.searchQuery) }
        val tokens = base
            .split(" ")
            .filter { it.length >= 2 && it !in stopWords }

        val candidates = LinkedHashSet<String>()

        when (intent.detectedCategory) {
            "TVs" -> {
                candidates.add("smart tv")
                candidates.add("televisao smart")
                candidates.add("android tv")
                candidates.add("tv led")
            }
            "Smartphones" -> {
                if (intent.detectedBrand == null) {
                    candidates.add("smartphone")
                    candidates.add("celular android")
                }
            }
            "Notebooks e Informática" -> {
                if (intent.normalizedQuery.contains("notebook")) {
                    candidates.add("laptop")
                }
            }
            "Casa e Cozinha" -> {
                if (intent.normalizedQuery.contains("air fryer")) {
                    candidates.add("fritadeira eletrica")
                } else if (intent.normalizedQuery.contains("micro ondas")) {
                    candidates.add("microondas")
                }
            }
            "Áudio" -> {
                if (intent.normalizedQuery.contains("fone bluetooth")) {
                    candidates.add("fone de ouvido bluetooth")
                    candidates.add("earbuds tws")
                } else if (intent.normalizedQuery.contains("caixa de som")) {
                    candidates.add("speaker bluetooth")
                }
            }
        }

        if (tokens.size >= 3) {
            candidates.add(tokens.take(2).joinToString(" "))
            candidates.add("${tokens.first()} ${tokens.last()}")
        }
        if (tokens.size >= 2) {
            val head = tokens.first()
            if (head.length >= 3 && head != "smart" && head != "placa" && head != "caixa") {
                candidates.add(head)
            }
        }
        candidates.remove(base)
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
        // Only prepend a category noun for single-product categories (e.g., bare "Galaxy S24" -> "smartphone Galaxy S24",
        // "PS5" -> "console PS5"). Never prepend unrelated nouns across multi-product categories
        // (e.g., never turn "microfone" into "fone bluetooth microfone" or "mesa" into "cadeira mesa").
        val safePrefix = when (intent.detectedCategory) {
            "Smartphones" -> if (intent.normalizedQuery.contains("smartphone") || intent.normalizedQuery.contains("celular")) null else "smartphone"
            "TVs" -> if (intent.normalizedQuery.contains("smart tv") || intent.normalizedQuery.contains("televisao") || intent.normalizedQuery.contains("televisor")) null else "smart tv"
            "Games" -> if (intent.normalizedQuery.contains("console") || intent.normalizedQuery.contains("video game")) null else "console"
            else -> null
        } ?: return null
        if (intent.normalizedQuery.contains(safePrefix)) return null
        return "$safePrefix ${intent.searchQuery}"
    }

    fun parse(rawQuery: String): SearchIntent {
        val cleaned = rawQuery.trim().take(120)
        val rawNormalized = normalize(cleaned)
        val normalized = canonicalizeQuery(rawNormalized, applyFuzzyCorrection = true)
        val tokens = normalized.split(" ").filter { it.isNotBlank() }
        val stemmedTokens = tokens.map(::stemPortugueseWord)
        val stemmedQuery = stemmedTokens.joinToString(" ")

        val detectedBrand = tokens.firstNotNullOfOrNull { knownBrands[it] ?: knownBrands[stemPortugueseWord(it)] }
            ?: knownBrands.entries.firstOrNull { (k, _) ->
                if (k.length <= 3) tokens.contains(k) || stemmedTokens.contains(k)
                else normalized.contains(k) || stemmedQuery.contains(k)
            }?.value

        val isPcHardware = pcHardwareKeywords.any { kw ->
            if (kw.contains(" ")) normalized.contains(kw) || stemmedQuery.contains(kw)
            else tokens.contains(kw) || stemmedTokens.contains(kw)
        }

        val userWantsAccessory = !isPcHardware && (
            deviceAccessoryPhrases.any { kw ->
                if (kw.contains(" ")) normalized.contains(kw) || stemmedQuery.contains(kw)
                else tokens.contains(kw) || stemmedTokens.contains(kw)
            } || softAccessoryLeadingWords.any { tokens.contains(it) || stemmedTokens.contains(it) }
        )

        val matchedCategory = categoryRules.firstOrNull { rule ->
            rule.keywords.any { kw ->
                if (kw.contains(" ")) normalized.contains(kw) || stemmedQuery.contains(kw)
                else tokens.contains(kw) || stemmedTokens.contains(kw)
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
                normalized.contains("echo dot") || normalized.contains("alexa") -> 140.0
                normalized.contains("airpods") -> 120.0
                normalized.contains("microfone") -> 14.0
                normalized.contains("fone") || normalized.contains("earbuds") || normalized.contains("headset") || normalized.contains("headphone") -> 18.0
                normalized.contains("smart tv") || normalized.contains("televisao") || normalized.contains("televisor") -> 420.0
                normalized.contains("projetor") || normalized.contains("soundbar") -> 140.0
                normalized.contains("geladeira") || normalized.contains("lavadora") || normalized.contains("lava e seca") -> 750.0
                normalized.contains("ar condicionado") -> 900.0
                normalized.contains("micro ondas") -> 300.0
                normalized.contains("air fryer") || normalized.contains("fritadeira") -> 130.0
                else -> baseMin
            }
        }

        // Preserve user's original formatting unless canonicalization/fuzzy fixed a glued/misspelled term
        val effectiveSearchQuery = if (normalized != rawNormalized && normalized.isNotBlank()) {
            normalized
        } else {
            cleaned
        }

        return SearchIntent(
            rawQuery = cleaned,
            normalizedQuery = normalized,
            detectedBrand = detectedBrand,
            modelTokens = modelTokens,
            detectedCategory = if (userWantsAccessory) "Acessórios" else matchedCategory?.label,
            userWantsAccessory = userWantsAccessory,
            estimatedMinMainItemPrice = minPrice,
            searchQuery = effectiveSearchQuery,
        )
    }

    /**
     * Automatic batch-level median price outlier filter: detects abnormally cheap listings
     * (< 22% of the batch median when median >= R$ 180) that slipped past keyword rules
     * (e.g., unlisted accessories, spare parts, or misleading spam in ANY product category).
     */
    fun filterPriceOutliers(
        scoredOffers: List<ProductOffer>,
        intent: SearchIntent,
        smartFilterEnabled: Boolean,
    ): List<ProductOffer> {
        if (!smartFilterEnabled || intent.userWantsAccessory) return scoredOffers
        if (intent.detectedCategory == "Hardware e PC") return scoredOffers

        val priced = scoredOffers.filter { !it.priceUnavailable && it.priceBrl > 0.0 }
        if (priced.size < 5) return scoredOffers

        val sortedPrices = priced.map { it.priceBrl }.sorted()
        val median = sortedPrices[sortedPrices.size / 2]
        if (median < 180.0) return scoredOffers

        val dynamicFloor = median * 0.22
        val cleaned = scoredOffers.filter { offer ->
            offer.priceUnavailable || offer.priceBrl >= dynamicFloor
        }
        // Safety guard: never wipe out the batch
        return if (cleaned.size >= 2) cleaned else scoredOffers
    }

    private fun extractSemanticUnits(normalizedQuery: String, fallbackTokens: List<String>): List<String> {
        var remaining = normalizedQuery
        val units = mutableListOf<String>()
        for ((phrase, rx) in semanticMultiWordPatterns) {
            if (remaining.contains(phrase) && rx.containsMatchIn(remaining)) {
                units.add(phrase)
                remaining = multiSpaceRegex.replace(rx.replace(remaining, " "), " ").trim()
            }
        }
        val leftover = remaining.split(" ")
            .filter { it.length >= 2 && it !in stopWords && !specOnlyRegex.matches(it) }
        units.addAll(leftover)
        return units.distinct().ifEmpty { fallbackTokens }
    }

    private fun extractPackUnitCount(normText: String): Int {
        var maxCount = 0
        for (match in multiUnitPackRegex.findAll(normText)) {
            val n = match.groupValues[1].toIntOrNull() ?: 0
            if (n > maxCount) maxCount = n
        }
        for (match in explicitUnitCountRegex.findAll(normText)) {
            val n = match.groupValues[1].toIntOrNull() ?: 0
            if (n > maxCount) maxCount = n
        }
        return maxCount
    }

    private fun matchesSemanticUnit(
        unit: String,
        normTitle: String,
        titleTokens: Set<String>,
        titleStemTokens: Set<String>,
    ): Boolean {
        if (containsTerm(normTitle, titleTokens, unit, titleStemTokens)) return true

        val stemmedUnit = if (unit.contains(" ")) {
            unit.split(" ").joinToString(" ") { stemPortugueseWord(it) }
        } else {
            stemPortugueseWord(unit)
        }
        if (stemmedUnit != unit && containsTerm(normTitle, titleTokens, stemmedUnit, titleStemTokens)) {
            return true
        }

        val expanded = unitExpansions[unit] ?: unitExpansions[stemmedUnit]
        if (expanded != null) {
            return expanded.any { syn -> containsTerm(normTitle, titleTokens, syn, titleStemTokens) }
        }
        return false
    }

    private fun containsTerm(
        normText: String,
        textTokens: Set<String>,
        term: String,
        textStemTokens: Set<String> = emptySet(),
    ): Boolean {
        if (term.contains(" ")) {
            if (normText.contains(term)) return true
            if (textStemTokens.isNotEmpty()) {
                val termWords = term.split(" ").filter { it.isNotBlank() }
                if (termWords.size >= 2 && termWords.all { stemPortugueseWord(it) in textStemTokens }) {
                    return true
                }
            }
            return false
        }
        val stemmedTerm = stemPortugueseWord(term)
        return if (term.length <= 3) {
            textTokens.contains(term) || (textStemTokens.isNotEmpty() && textStemTokens.contains(stemmedTerm))
        } else {
            textTokens.contains(term) ||
                normText.contains(term) ||
                (textStemTokens.isNotEmpty() && textStemTokens.contains(stemmedTerm))
        }
    }

    fun evaluateAndScore(
        offer: ProductOffer,
        intent: SearchIntent,
        smartFilterEnabled: Boolean,
    ): ProductOffer? {
        val normTitle = canonicalizeQuery(normalize(offer.title), applyFuzzyCorrection = false)
        if (normTitle.isBlank()) return null

        val titleWordList = normTitle.split(" ").filter { it.isNotBlank() }
        val titleTokens = titleWordList.toSet()
        val titleStemTokens = titleWordList.map(::stemPortugueseWord).toSet()
        val leadingTitleText = titleWordList.take(4).joinToString(" ")
        val leadingTitleTokens = titleWordList.take(4).toSet()
        val queryTokens = intent.normalizedQuery.split(" ").filter { it.isNotBlank() }
        val queryStemTokens = queryTokens.map(::stemPortugueseWord)

        val categoryRule = categoryRules.firstOrNull { it.label == intent.detectedCategory }
        val shouldApplyDeviceAccessoryFilter = smartFilterEnabled &&
            !intent.userWantsAccessory &&
            categoryRule?.applyFinishedDeviceAccessoryFilter == true

        val minFloor = intent.estimatedMinMainItemPrice
        val hasKnownPrice = !offer.priceUnavailable && offer.priceBrl > 0.0
        val isFullPricedMainItem = hasKnownPrice && minFloor != null && offer.priceBrl >= minFloor

        // 0. Block broken/scrap listings unless the user explicitly searched for them
        val userAskedUsedOrDefective = hardDefectivePhrases.any { intent.normalizedQuery.contains(it) } ||
            softUsedTerms.any { intent.normalizedQuery.contains(it) }
        if (smartFilterEnabled && !userAskedUsedOrDefective) {
            val isBrokenOrScrap = hardDefectivePhrases.any { phrase ->
                containsTerm(normTitle, titleTokens, phrase)
            }
            if (isBrokenOrScrap) return null
        }

        if (shouldApplyDeviceAccessoryFilter) {
            // 1. Price floor sanity check (only when price is known)
            if (hasKnownPrice && minFloor != null && offer.priceBrl < minFloor) {
                return null
            }

            // 2. Device spare-part & case phrases (plus intent-scoped "para <device>" & "compativel com")
            val hasHardPhrase = deviceAccessoryPhrases.any { kw ->
                if (intent.normalizedQuery.contains(kw)) false
                else containsTerm(normTitle, titleTokens, kw)
            }
            val hasScopedTargetPhrase = categoryScopedTargetPhrases.any { (phrase, appliesToIntent) ->
                appliesToIntent(intent) &&
                    !intent.normalizedQuery.contains(phrase) &&
                    containsTerm(normTitle, titleTokens, phrase)
            }
            val hasCompatibleWith = normTitle.contains("compativel com")
            if (hasHardPhrase || hasScopedTargetPhrase || hasCompatibleWith) {
                val startsWithHard = titleWordList.take(3).any {
                    it in softAccessoryLeadingWords || it == "capinha" || it == "pelicula" || it == "kit"
                }
                val titleStartsWithSearchedProduct = queryStemTokens.any { qt ->
                    qt.length >= 4 && titleWordList.take(3).any { w ->
                        w == qt || stemPortugueseWord(w) == qt
                    }
                }
                val compatibleTargetsSearchedProduct = hasCompatibleWith && (
                    queryStemTokens.any { qt ->
                        qt.length >= 3 && normTitle.contains("compativel com $qt")
                    } ||
                        intent.detectedBrand?.let { normTitle.contains("compativel com ${normalize(it)}") } == true
                    )
                val hasAlwaysAccessoryPhrase = hasScopedTargetPhrase ||
                    compatibleTargetsSearchedProduct ||
                    normTitle.contains("placa mae") ||
                    normTitle.contains("display frontal") ||
                    normTitle.contains("peca reposicao") ||
                    normTitle.contains("peca de reposicao") ||
                    normTitle.contains("caixa vazia")
                if (hasAlwaysAccessoryPhrase || startsWithHard || (!isFullPricedMainItem && !titleStartsWithSearchedProduct)) {
                    return null
                }
            }

            // 2b. Microphone searches must not surface Bluetooth earbuds/headphones that only mention "com microfone"
            val userSearchedMicOnly = intent.normalizedQuery.contains("microfone") &&
                earbudSubjectTerms.none { it in queryTokens || it in queryStemTokens }
            if (userSearchedMicOnly) {
                val leadingHasEarbud = titleWordList.take(6).any { it in earbudSubjectTerms }
                val leadingStartsWithMic = titleWordList.take(3).any {
                    it.startsWith("microfone") || it.startsWith("microphone")
                }
                if (leadingHasEarbud && !leadingStartsWithMic) {
                    return null
                }
            }

            // 3. Soft accessory words at the very start of the title (the leading product noun)
            val startsWithSoftAccessory = titleWordList.take(2).any {
                it in softAccessoryLeadingWords && it !in queryTokens
            }
            if (startsWithSoftAccessory) return null
            if (!isFullPricedMainItem && !offer.priceUnavailable) {
                val hasAnySoft = softAccessoryLeadingWords.any { it in titleTokens && it !in queryTokens }
                if (hasAnySoft) return null
            }

            // 4a. Hard cross-category conflicts (blocked anywhere in title)
            val hardConflict = categoryRule.hardConflictingKeywords.any { bad ->
                if (intent.normalizedQuery.contains(bad)) false
                else containsTerm(normTitle, titleTokens, bad)
            }
            if (hardConflict) return null

            // 4b. Leading/subject conflicts (blocked if in first 4 words OR if price < floor)
            val leadingConflict = categoryRule.leadingConflictingKeywords.any { bad ->
                if (intent.normalizedQuery.contains(bad)) false
                else if (containsTerm(leadingTitleText, leadingTitleTokens, bad)) true
                else !isFullPricedMainItem && containsTerm(normTitle, titleTokens, bad)
            }
            if (leadingConflict) return null

            // 4c. Required category keywords when defined (e.g., TVs must mention TV/Televisor/QLED/OLED)
            if (categoryRule.requiredAnyKeywords.isNotEmpty()) {
                val hasRequired = categoryRule.requiredAnyKeywords.any { req ->
                    containsTerm(normTitle, titleTokens, req)
                }
                if (!hasRequired) return null
            }

            // 5. Enforce primary product anchor OR brand+model match (directional synonym-aware + singular/plural)
            val queryAnchors = queryTokens.filter {
                it in primaryProductAnchors || stemPortugueseWord(it) in primaryProductAnchors
            }
            if (queryAnchors.isNotEmpty()) {
                val hasAnchor = queryAnchors.any { anchor ->
                    matchesSemanticUnit(anchor, normTitle, titleTokens, titleStemTokens)
                }
                val brandMatched = intent.detectedBrand?.let { normTitle.contains(normalize(it)) } == true
                val modelDigitMatched = intent.modelTokens.any { it.any(Char::isDigit) && normTitle.contains(it) }
                if (!hasAnchor && !(brandMatched && modelDigitMatched)) return null
            }
        } else if (smartFilterEnabled && !intent.userWantsAccessory) {
            if (normTitle.contains("caixa vazia")) return null

            if (intent.detectedCategory == "Hardware e PC") {
                val userAskedTinyPart = hardwareTinyLeadingWords.any { it in queryTokens || it in queryStemTokens }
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
                val userAskedPart = universalPartLeadingWords.any { it in queryTokens || it in queryStemTokens }
                if (!userAskedPart) {
                    val startsWithPart = titleWordList.take(2).any { it in universalPartLeadingWords && it != "kit" }
                    val hasPartPhrase = universalPartPhrases.any { normTitle.contains(it) }
                    val hasForTargetPattern = queryStemTokens.any { qt ->
                        qt.length >= 4 && (normTitle.contains("para $qt") || normTitle.contains("p $qt"))
                    }
                    if (startsWithPart || hasPartPhrase || hasForTargetPattern) {
                        return null
                    }
                }
            }
        }

        // 5b. Multi-pack / bulk wholesale guard unless the user explicitly asked for a kit/lot/pack
        val userWantsMultiPack = queryTokens.any { it in userMultiPackTokens } ||
            extractPackUnitCount(intent.normalizedQuery) >= 2
        val isHardwareCategory = intent.detectedCategory == "Hardware e PC"
        val isBulkWholesale = wholesaleTerms.any { term -> containsTerm(normTitle, titleTokens, term) }
        val detectedPackCount = extractPackUnitCount(normTitle)
        if (smartFilterEnabled && !userWantsMultiPack && !isHardwareCategory) {
            if (isBulkWholesale || detectedPackCount >= 6) {
                return null
            }
        }

        // 6. Strict model code & critical variant enforcement (e.g., "iPhone 15" rejects "iPhone 14",
        //    "Galaxy S24 Ultra" rejects base "Galaxy S24", "Smart TV 55" rejects "Smart TV 43")
        if (smartFilterEnabled && !intent.userWantsAccessory) {
            val criticalModelCodes = queryTokens.filter { token ->
                token.any(Char::isDigit) &&
                    !specOnlyRegex.matches(token) &&
                    token !in genericTechSpecTokens &&
                    token != "ps5" && token != "ps4"
            }
            for (code in criticalModelCodes) {
                val matchedCode = if (code.length <= 2) {
                    // For short numeric models ("15", "55", "32"), require exact token match or inch suffix
                    titleTokens.contains(code) ||
                        titleTokens.contains("${code}pol") ||
                        normTitle.contains("$code polegadas")
                } else {
                    // For alphanumeric models ("s24", "4060", "x99", "a55", "g54")
                    titleTokens.contains(code) || normTitle.contains(code)
                }
                if (!matchedCode) return null
            }

            val requestedVariants = queryTokens.filter { it in strictVariantQualifiers }
            for (variant in requestedVariants) {
                if (!containsTerm(normTitle, titleTokens, variant, titleStemTokens)) return null
            }
        }

        var score = 45

        val brand = intent.detectedBrand
        if (brand != null) {
            val normBrand = normalize(brand)
            val queryHasAnchorMatched = queryTokens.any {
                (it in primaryProductAnchors || stemPortugueseWord(it) in primaryProductAnchors) &&
                    matchesSemanticUnit(it, normTitle, titleTokens, titleStemTokens)
            }
            if (normTitle.contains(normBrand) || queryHasAnchorMatched) {
                score += 22
            } else if (shouldApplyDeviceAccessoryFilter) {
                return null
            } else {
                score -= 10
            }
        }

        val fallbackMeaningful = intent.modelTokens.filterNot { specOnlyRegex.matches(it) }
            .ifEmpty { intent.modelTokens }
            .ifEmpty { queryTokens.filter { it.length >= 2 && it !in stopWords } }
        val semanticUnits = extractSemanticUnits(intent.normalizedQuery, fallbackMeaningful)
            .filterNot { unit -> brand != null && unit.equals(normalize(brand), ignoreCase = true) }
            .ifEmpty { fallbackMeaningful }

        if (semanticUnits.isNotEmpty()) {
            val matchedCount = semanticUnits.count { unit ->
                matchesSemanticUnit(unit, normTitle, titleTokens, titleStemTokens)
            }
            val ratio = matchedCount.toDouble() / semanticUnits.size.toDouble()
            score += (ratio * 35.0).toInt()

            if (smartFilterEnabled) {
                val minRequiredRatio = if (semanticUnits.size == 1) 1.0 else 0.45
                if (ratio < minRequiredRatio) return null
            }
        }

        if (intent.detectedCategory == "Hardware e PC") {
            val isCoreHardware = hardwareCoreProductPhrases.any { phrase ->
                containsTerm(normTitle, titleTokens, phrase)
            }
            if (isCoreHardware) score += 12
        }

        // 7. Technical attribute precision scoring (storage, voltage, resolution, TV inches)
        var hasConflictingSpec = false
        val requestedStorage = queryTokens.filter { storageRegex.matches(it) }
        if (requestedStorage.isNotEmpty()) {
            val titleStorage = titleTokens.filter { storageRegex.matches(it) }
            if (requestedStorage.any { it in titleTokens || normTitle.contains(it) }) {
                score += 10
            } else if (titleStorage.isNotEmpty()) {
                // Title explicitly states a different capacity (e.g. 128GB when user asked 256GB)
                score -= 16
                hasConflictingSpec = true
            }
        }

        val requestedVoltage = queryTokens.firstOrNull { voltageRegex.matches(it) }
        if (requestedVoltage != null) {
            val wants110 = requestedVoltage == "110v" || requestedVoltage == "127v"
            val titleHas110 = titleTokens.contains("110v") || titleTokens.contains("127v")
            val titleHas220 = titleTokens.contains("220v")
            val titleHasBivolt = titleTokens.contains("bivolt")
            when {
                requestedVoltage == "bivolt" && titleHasBivolt -> score += 10
                wants110 && (titleHas110 || titleHasBivolt) -> score += 10
                requestedVoltage == "220v" && (titleHas220 || titleHasBivolt) -> score += 10
                wants110 && titleHas220 -> {
                    score -= 18
                    hasConflictingSpec = true
                }
                requestedVoltage == "220v" && titleHas110 -> {
                    score -= 18
                    hasConflictingSpec = true
                }
            }
        }

        val otherSpecs = queryTokens.filter {
            (specOnlyRegex.matches(it) && !storageRegex.matches(it) && !voltageRegex.matches(it)) ||
                it in genericTechSpecTokens ||
                (intent.detectedCategory == "TVs" && it in tvInchValues)
        }
        if (otherSpecs.isNotEmpty()) {
            val matchedSpecs = otherSpecs.count { containsTerm(normTitle, titleTokens, it) }
            score += (matchedSpecs * 6).coerceAtMost(14)
        }

        // 8. Demote used / refurbished / display-model listings unless user asked for them
        val isUsedOrRefurb = !userAskedUsedOrDefective && softUsedTerms.any { term ->
            containsTerm(normTitle, titleTokens, term)
        }
        if (isUsedOrRefurb) {
            score -= 22
        }

        // 8b. Demote small multi-packs (e.g. "Kit 4 cadeiras", "2 unidades") when user searched for a single item
        val isDemotedMultiPack = !userWantsMultiPack && !isHardwareCategory && detectedPackCount in 2..5
        if (isDemotedMultiPack) {
            score -= 20
        }

        if (intent.normalizedQuery.length >= 3 && normTitle.contains(intent.normalizedQuery)) {
            score += 14
        }

        if (offer.freeShipping) score += 3
        if ((offer.soldCount ?: 0) >= 50) score += 4
        if ((offer.rating ?: 0.0) >= 4.5) score += 3

        val maxAllowedScore = minOf(
            if (isUsedOrRefurb) 74 else 100,
            if (isDemotedMultiPack) 76 else 100,
            if (hasConflictingSpec) 82 else 100,
        )
        val finalScore = score.coerceIn(10, maxAllowedScore)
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
