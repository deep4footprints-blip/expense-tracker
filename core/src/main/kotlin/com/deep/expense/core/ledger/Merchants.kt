package com.deep.expense.core.ledger

/**
 * E1 + E2 + E3: turns VPAs and card descriptors into canonical merchants, and separates people from merchants.
 * The seed dictionary is matched on lower-cased, de-noised text; first match wins.
 */
data class MerchantHit(val name: String, val category: String?, val isPerson: Boolean = false)

object Merchants {
    private data class Seed(val pattern: Regex, val name: String, val category: String)
    private fun s(p: String, name: String, cat: String) = Seed(Regex(p), name, cat)

    // ~200 common Indian merchants. Extend from your census; user aliases (E6) always win over these.
    private val seeds: List<Seed> = listOf(
        s("swiggy\\s*instamart|instamart", "Swiggy Instamart", "food.groceries"),
        s("swiggy", "Swiggy", "food.delivery"), s("zomato|zomato", "Zomato", "food.delivery"),
        s("blinkit|grofers", "Blinkit", "food.groceries"), s("zepto|kiranakart", "Zepto", "food.groceries"),
        s("bigbasket|bbnow|innovative retail", "BigBasket", "food.groceries"), s("dmart|avenue supermarts", "DMart", "food.groceries"),
        s("jiomart", "JioMart", "food.groceries"), s("reliance (fresh|smart|retail)|smart bazaar", "Reliance Retail", "food.groceries"),
        s("nature'?s basket", "Nature's Basket", "food.groceries"), s("licious", "Licious", "food.groceries"),
        s("country ?delight", "Country Delight", "food.groceries"), s("milkbasket", "Milkbasket", "food.groceries"),
        s("eatclub|box8", "EatClub", "food.delivery"), s("dominos|domino's|jubilant food", "Domino's", "food.dining"),
        s("mcdonald|hardcastle|connaught plaza", "McDonald's", "food.dining"), s("kfc|devyani", "KFC", "food.dining"),
        s("pizza ?hut", "Pizza Hut", "food.dining"), s("burger ?king|restaurant brands asia", "Burger King", "food.dining"),
        s("starbucks|tata starbucks", "Starbucks", "food.cafe"), s("third wave|twc", "Third Wave Coffee", "food.cafe"),
        s("blue tokai", "Blue Tokai", "food.cafe"), s("chaayos", "Chaayos", "food.cafe"), s("cafe coffee day|ccd\\b", "Café Coffee Day", "food.cafe"),
        s("haldiram", "Haldiram's", "food.dining"), s("barbeque nation", "Barbeque Nation", "food.dining"),
        s("dineout|eazydiner", "Dining app", "food.dining"),
        s("amazon ?pay ?(india)?.*(recharge|bill)", "Amazon Pay bills", "util.mobile"),
        s("amazon|amzn", "Amazon", "shop.ecommerce"), s("flipkart|fkrt", "Flipkart", "shop.ecommerce"),
        s("myntra", "Myntra", "shop.apparel"), s("ajio", "AJIO", "shop.apparel"), s("meesho", "Meesho", "shop.ecommerce"),
        s("nykaa", "Nykaa", "shop.personal"), s("tata ?cliq", "Tata CLiQ", "shop.ecommerce"), s("snapdeal", "Snapdeal", "shop.ecommerce"),
        s("croma", "Croma", "shop.electronics"), s("reliance digital", "Reliance Digital", "shop.electronics"),
        s("vijay sales", "Vijay Sales", "shop.electronics"), s("apple (india|store)|itunes|apple\\.com", "Apple", "shop.electronics"),
        s("decathlon", "Decathlon", "shop.apparel"), s("h ?& ?m\\b|hennes", "H&M", "shop.apparel"), s("zara", "Zara", "shop.apparel"),
        s("uniqlo", "Uniqlo", "shop.apparel"), s("westside|trent", "Westside", "shop.apparel"), s("lifestyle", "Lifestyle", "shop.apparel"),
        s("shoppers stop", "Shoppers Stop", "shop.apparel"), s("pantaloons", "Pantaloons", "shop.apparel"), s("max fashion", "Max", "shop.apparel"),
        s("ikea", "IKEA", "home.furnishing"), s("pepperfry", "Pepperfry", "home.furnishing"), s("urban ?ladder", "Urban Ladder", "home.furnishing"),
        s("urban ?company|urbanclap", "Urban Company", "home.services"), s("housejoy", "Housejoy", "home.services"),
        s("nobroker", "NoBroker", "home.rent"), s("nestaway", "Nestaway", "home.rent"),
        s("mygate", "MyGate", "home.maintenance"), s("nobrokerhood|adda\\b|apnacomplex", "Society app", "home.maintenance"),
        s("\\buber", "Uber", "transport.cabs"), s("\\bola\\b|olacabs|ani technologies", "Ola", "transport.cabs"),
        s("rapido|roppen", "Rapido", "transport.cabs"), s("blusmart", "BluSmart", "transport.cabs"), s("namma yatri", "Namma Yatri", "transport.cabs"),
        s("indian ?oil|iocl", "Indian Oil", "transport.fuel"), s("bharat ?petroleum|bpcl", "Bharat Petroleum", "transport.fuel"),
        s("hindustan ?petroleum|hpcl", "HP Petrol", "transport.fuel"), s("\\bshell\\b", "Shell", "transport.fuel"), s("nayara", "Nayara", "transport.fuel"),
        s("jio-?bp|reliance bp", "Jio-bp", "transport.fuel"), s("fuel|petrol|filling station", "Fuel station", "transport.fuel"),
        s("mumbai metro|mmrda|metro rail|dmrc|bmrcl", "Metro", "transport.transit"), s("irctc", "IRCTC", "life.travel"),
        s("fastag|netc\\b|\\btoll plaza|toll ?(charge|fee)", "FASTag / tolls", "transport.tolls"), s("park\\+|parkplus|parking", "Parking", "transport.tolls"),
        s("indigo|interglobe", "IndiGo", "life.travel"), s("air ?india", "Air India", "life.travel"), s("akasa", "Akasa Air", "life.travel"),
        s("spicejet", "SpiceJet", "life.travel"), s("vistara", "Vistara", "life.travel"),
        s("makemytrip|mmt\\b", "MakeMyTrip", "life.travel"), s("goibibo", "Goibibo", "life.travel"), s("cleartrip", "Cleartrip", "life.travel"),
        s("ixigo", "ixigo", "life.travel"), s("easemytrip", "EaseMyTrip", "life.travel"), s("yatra", "Yatra", "life.travel"),
        s("oyo", "OYO", "life.travel"), s("airbnb", "Airbnb", "life.travel"), s("booking\\.com", "Booking.com", "life.travel"),
        s("agoda", "Agoda", "life.travel"), s("taj hotels|ihcl", "Taj", "life.travel"), s("marriott", "Marriott", "life.travel"),
        s("redbus", "redBus", "life.travel"), s("abhibus", "AbhiBus", "life.travel"),
        s("netflix", "Netflix", "util.ott"), s("spotify", "Spotify", "util.ott"), s("hotstar|jiocinema|jiohotstar|novi digital", "JioHotstar", "util.ott"),
        s("prime video|primevideo|amazon prime", "Amazon Prime", "util.ott"), s("youtube|google ?play|google \\*|googleplay", "Google / YouTube", "util.ott"),
        s("sonyliv", "SonyLIV", "util.ott"), s("zee5", "ZEE5", "util.ott"), s("apple ?music|icloud", "Apple services", "util.ott"),
        s("tata ?play|tatasky", "Tata Play", "util.ott"), s("dish ?tv", "Dish TV", "util.ott"), s("airtel ?(dth|digital)", "Airtel DTH", "util.ott"),
        s("jio(?!mart|cinema|hotstar)|reliance jio", "Jio", "util.mobile"), s("airtel(?! ?dth| ?digital| ?payments)", "Airtel", "util.mobile"),
        s("vodafone|\\bvi\\b|vodafone idea", "Vi", "util.mobile"), s("bsnl", "BSNL", "util.mobile"),
        s("act fibernet|atria convergence", "ACT Fibernet", "util.broadband"), s("hathway", "Hathway", "util.broadband"),
        s("excitel", "Excitel", "util.broadband"), s("tikona", "Tikona", "util.broadband"), s("you broadband", "YOU Broadband", "util.broadband"),
        s("adani ?electricity|aeml", "Adani Electricity", "util.electricity"), s("tata power", "Tata Power", "util.electricity"),
        s("bses", "BSES", "util.electricity"), s("best undertaking|best electricity", "BEST", "util.electricity"), s("msedcl|mahadiscom|mahavitaran", "MSEDCL", "util.electricity"),
        s("bescom", "BESCOM", "util.electricity"), s("torrent power", "Torrent Power", "util.electricity"), s("mgvcl|ugvcl|dgvcl|pgvcl", "Gujarat DISCOM", "util.electricity"),
        s("electricity|power distribution", "Electricity", "util.electricity"),
        s("mahanagar gas|mgl\\b", "Mahanagar Gas", "util.gas"), s("indraprastha gas|igl\\b", "IGL", "util.gas"), s("adani total gas", "Adani Gas", "util.gas"),
        s("indane|hp gas|bharat ?gas|lpg", "LPG", "util.gas"), s("water (board|bill)|jal board|bmc water", "Water", "util.water"),
        s("apollo pharmacy|apollo 24", "Apollo Pharmacy", "health.pharmacy"), s("pharmeasy", "PharmEasy", "health.pharmacy"),
        s("netmeds", "Netmeds", "health.pharmacy"), s("1mg|tata 1mg", "Tata 1mg", "health.pharmacy"), s("medplus", "MedPlus", "health.pharmacy"),
        s("wellness forever", "Wellness Forever", "health.pharmacy"), s("pharmacy|chemist|medical store", "Pharmacy", "health.pharmacy"),
        s("practo", "Practo", "health.doctor"), s("thyrocare", "Thyrocare", "health.doctor"), s("dr\\.? lal|lal pathlabs", "Dr Lal PathLabs", "health.doctor"),
        s("metropolis", "Metropolis", "health.doctor"), s("hospital|clinic|diagnostic", "Hospital / clinic", "health.doctor"),
        s("cult\\.?fit|curefit", "cult.fit", "health.fitness"), s("gym|fitness", "Gym", "health.fitness"),
        s("\\blic\\b|life insurance corp", "LIC", "health.insurance"), s("hdfc life", "HDFC Life", "health.insurance"),
        s("icici (pru|lombard)", "ICICI insurance", "health.insurance"), s("star health", "Star Health", "health.insurance"),
        s("niva bupa|max bupa", "Niva Bupa", "health.insurance"), s("care health|religare health", "Care Health", "health.insurance"),
        s("acko", "ACKO", "health.insurance"), s("digit insurance|go digit", "Digit", "health.insurance"), s("policybazaar", "Policybazaar", "health.insurance"),
        s("bajaj allianz", "Bajaj Allianz", "health.insurance"), s("tata aig", "Tata AIG", "health.insurance"),
        s("bookmyshow|bigtree", "BookMyShow", "life.entertainment"), s("pvr|inox", "PVR INOX", "life.entertainment"),
        s("\\bdistrict app|paytm insider|insider\\.in", "District / Insider", "life.entertainment"), s("steam|playstation|xbox", "Gaming", "life.entertainment"),
        s("byju|unacademy|udemy|coursera|upgrad|simplilearn", "Online learning", "life.education"), s("school|college|university|tuition", "Education", "life.education"),
        s("kindle|audible", "Kindle / Audible", "life.entertainment"),
        s("tanishq|titan|caratlane|kalyan jewel|malabar gold", "Jewellery", "shop.personal"),
        s("lenskart", "Lenskart", "shop.personal"), s("bewakoof", "Bewakoof", "shop.apparel"), s("firstcry", "FirstCry", "shop.ecommerce"),
        s("dunzo", "Dunzo", "food.groceries"), s("porter", "Porter", "home.services"), s("shadowfax|delhivery|bluedart|dtdc", "Courier", "home.services"),
        s("income ?tax|tin-?nsdl|cbdt|gst|egov|e-?challan|traffic", "Govt / taxes", "fin.taxes"),
        s("late (payment )?fee|finance charge|interest charged|annual fee|joining fee|overlimit|cash advance fee", "Card fees", "fin.fees"),
        s("sms (alert )?charges|min(imum)? balance|non-maintenance|amb charges|atm charges|debit card (annual )?fee|ecs return|nach return|bounce charges|cheque return", "Bank charges", "fin.charges"),
        s("convenience fee|platform fee", "Convenience fees", "fin.fees"),
        // ---- more Indian merchants (v11)
        s("faasos|behrouz|rebel foods|oven story", "Rebel Foods", "food.delivery"), s("magicpin", "magicpin", "food.dining"),
        s("chai ?point", "Chai Point", "food.cafe"), s("wow ?momo", "Wow! Momo", "food.dining"), s("subway", "Subway", "food.dining"),
        s("taco bell", "Taco Bell", "food.dining"), s("baskin|naturals ice|ice ?cream", "Ice cream", "food.cafe"), s("theobroma", "Theobroma", "food.cafe"),
        s("freshtohome", "FreshToHome", "food.groceries"), s("big ?bazaar", "Big Bazaar", "food.groceries"), s("more retail|more supermarket", "More", "food.groceries"),
        s("spencer", "Spencer's", "food.groceries"), s("star bazaar", "Star Bazaar", "food.groceries"), s("ratnadeep", "Ratnadeep", "food.groceries"),
        s("nilgiris", "Nilgiris", "food.groceries"), s("metro cash", "Metro Cash & Carry", "food.groceries"), s("lulu", "Lulu", "food.groceries"),
        s("vishal mega", "Vishal Mega Mart", "food.groceries"), s("flipkart minutes", "Flipkart Minutes", "food.groceries"),
        s("bata", "Bata", "shop.apparel"), s("\\bnike\\b", "Nike", "shop.apparel"), s("adidas", "Adidas", "shop.apparel"), s("puma", "Puma", "shop.apparel"),
        s("snitch", "Snitch", "shop.apparel"), s("souled store", "The Souled Store", "shop.apparel"), s("fabindia", "Fabindia", "shop.apparel"),
        s("purplle", "Purplle", "shop.personal"), s("mamaearth|honasa", "Mamaearth", "shop.personal"), s("tira\\b", "Tira", "shop.personal"),
        s("samsung", "Samsung", "shop.electronics"), s("oneplus", "OnePlus", "shop.electronics"), s("xiaomi|\\bmi store", "Xiaomi", "shop.electronics"),
        s("boat lifestyle|imagine marketing", "boAt", "shop.electronics"), s("wakefit", "Wakefit", "home.furnishing"), s("home ?centre", "Home Centre", "home.furnishing"),
        s("livspace", "Livspace", "home.furnishing"), s("rentomojo|furlenco", "Furniture rental", "home.furnishing"),
        s("zoomcar|revv", "Self-drive rental", "transport.cabs"), s("yulu|bounce|vogo", "Bike rental", "transport.cabs"), s("\\buts\\b|railway", "Indian Railways", "transport.transit"),
        s("best bus|chalo", "Bus pass", "transport.transit"), s("physics ?wallah|vedantu|toppr|whitehat", "Online learning", "life.education"),
        s("truemeds", "Truemeds", "health.pharmacy"), s("healthians|redcliffe|orange health", "Lab tests", "health.doctor"), s("healthifyme", "HealthifyMe", "health.fitness"),
        s("aha\\b|hoichoi|lionsgate|discovery\\+", "OTT", "util.ott"), s("chatgpt|openai|claude|anthropic|notion|canva|microsoft|adobe", "Software subscription", "util.ott"),
        s("passport|uidai|aadhaar|rto\\b|parivahan", "Govt services", "fin.taxes"), s("ketto|milaap|give ?india|donation|temple|devasthan|\\btrust\\b|foundation", "Donation", "life.gifts"),
        s("dream ?11|my11circle|mpl\\b|rummy|poker|winzo", "Gaming apps", "life.entertainment"),
        s("lazypay|simpl\\b|zestmoney|slice\\b", "Pay later", "fin.emi"), s("home credit|tata capital|hdb financial|idfc first loan", "Loan EMI", "fin.emi"),
    )

    // Generic shop-type words for merchants the dictionary doesn't know (e.g. "SAI KRUPA MEDICAL", "HOTEL AMBER").
    private val keywordCats: List<Pair<Regex, String>> = listOf(
        Regex("medical|pharma|chemist|drug") to "health.pharmacy",
        Regex("hospital|clinic|dental|diagnostic|patholog|\\blab\\b|nursing|physio|dr\\.? ") to "health.doctor",
        Regex("restaurant|dhaba|kitchen|biryani|pizza|caterer|bhojanalaya|thali|food court|\\bbar\\b|brew|pub\\b|grill") to "food.dining",
        Regex("cafe|coffee|\\btea\\b|chai|bakery|bakers|sweets|mithai|juice|ice ?cream|snacks|chaat") to "food.cafe",
        Regex("kirana|provision|general store|supermarket|super market|\\bmart\\b|grocery|vegetable|fruits?\\b|dairy|milk|\\bstores?\\b|traders") to "food.groceries",
        Regex("petrol|fuel|filling|service station|\\bhp\\b|\\bcng\\b") to "transport.fuel",
        Regex("salon|parlou?r|spa\\b|beauty|barber|hair") to "shop.personal",
        Regex("hotel|resort|lodge|inn\\b|stay|tours|travels") to "life.travel",
        Regex("garment|fashion|boutique|footwear|shoes|tailor|textile|cloth|saree|apparel") to "shop.apparel",
        Regex("electronic|mobile|computer|digital|telecom") to "shop.electronics",
        Regex("hardware|electrical|plumb|furniture|paint|glass|plywood|sanitary") to "home.services",
        Regex("laundry|dry ?clean|wash") to "home.services",
        Regex("stationer|book|xerox|print") to "life.education",
        Regex("school|academy|classes|coaching|institute|tuition") to "life.education",
        Regex("gym|fitness|yoga|sports") to "health.fitness",
        Regex("auto\\b|taxi|cab\\b|rickshaw") to "transport.cabs",
        Regex("parking") to "transport.tolls",
        Regex("wine|liquor|beer|spirits") to "life.entertainment",
        Regex("cinema|theatre|multiplex|gaming|club") to "life.entertainment",
        Regex("gift|florist|flower") to "life.gifts",
        Regex("society|chs\\b|co-?op hsg|maintenance|association") to "home.maintenance",
        Regex("insurance") to "health.insurance",
    )

    /** Category from shop-type words in the merchant name, when nothing better is known. */
    fun keywordCategory(name: String?): String? {
        val t = name?.lowercase() ?: return null
        return keywordCats.firstOrNull { it.first.containsMatchIn(t) }?.second
    }

    private val salary = Regex("(?i)(salary|\\bsal\\b|sal[ -]?cr|payroll|stipend|wages)")
    private val interest = Regex("(?i)(interest (credited|paid|cr)|int\\.? ?(pd|cr|paid)|\\bsb int|savings interest|fd interest|int on)")
    private val dividend = Regex("(?i)(dividend|\\bdiv\\b|ach cr.*(ltd|limited)|nach cr.*(ltd|limited)|buyback|redemption|refund of (mf|units))")
    private val rentIn = Regex("(?i)\\brent\\b")

    /** Income type for a non-refund credit, from the SMS text. */
    fun incomeCategory(body: String, counterparty: String?): String {
        val h = body + " " + (counterparty ?: "")
        return when {
            salary.containsMatchIn(h) -> "income.salary"
            interest.containsMatchIn(h) -> "income.interest"
            dividend.containsMatchIn(h) -> "income.dividend"
            rentIn.containsMatchIn(h) -> "income.rent"
            else -> Categories.INCOME
        }
    }

    private val corporateNoise = Regex("\\b(pvt|private|ltd|limited|llp|india|technologies|technology|tech|solutions|services|retail|online|payments?|internet|e-?commerce|enterprises?|ventures?|co\\b|inc)\\b")
    private val personVpa = Regex("^[0-9]{10}(-[0-9])?@")
    private val qrVpa = Regex("^(paytmqr|q[0-9]{5,}|bharatpe|bharatpe\\.|mab\\.|mabq|gpay-|yespay\\.|ezetap|pinelabs|razorpay|rzp|cf\\.|cashfree|payu|billdesk|phonepe\\.|merchant|bpe)")
    private val nameLike = Regex("^[A-Za-z]+(?: [A-Za-z]+){1,3}$")
    private val merchantWords = Regex("(?i)\\b(store|stores|shop|mart|traders|enterprises|foods?|cafe|hotel|restaurant|medical|pharma|agency|centre|center|services|retail|ltd|pvt|llp|petrol|kirana|bakery|sweets|telecom|motors)\\b")

    /** Clean a raw counterparty to a display string. */
    fun clean(raw: String): String {
        var s = raw.trim()
        if ('@' in s) s = s.substringBefore('@')
        s = s.replace(Regex("[*_]+"), " ").replace(Regex("\\b\\d{4,}\\b"), " ").replace(Regex("\\s{2,}"), " ").trim()
        return s.split(' ').joinToString(" ") { w -> if (w.length <= 3 && w.all { it.isUpperCase() }) w else w.lowercase().replaceFirstChar { it.uppercase() } }.ifBlank { raw.trim() }
    }

    fun lookupDictionary(text: String): MerchantHit? {
        val t = text.lowercase().replace(Regex("[^a-z0-9@.&' +\\-]"), " ")
        return seeds.firstOrNull { it.pattern.containsMatchIn(t) }?.let { MerchantHit(it.name, it.category) }
    }

    /**
     * Resolve a counterparty. aliases: user merges/renames (lower-case raw or cleaned -> canonical) — E6.
     */
    fun resolve(counterpartyRaw: String?, body: String, aliases: Map<String, String> = emptyMap(), people: Set<String> = emptySet()): MerchantHit? {
        val raw = counterpartyRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (raw != null) {
            val key = raw.lowercase()
            aliases[key]?.let { return MerchantHit(it, null, it in people) }
            val cleaned = clean(raw)
            aliases[cleaned.lowercase()]?.let { return MerchantHit(it, null, it in people) }
            lookupDictionary(raw)?.let { return it }
            if (cleaned in people) return MerchantHit(cleaned, "other.p2p", true)
            val isP2m = Regex("(?i)\\bp2m\\b").containsMatchIn(body)
            val isP2p = Regex("(?i)\\bp2[ap]\\b").containsMatchIn(body)
            val vpaPerson = '@' in key && personVpa.containsMatchIn(key)
            val qr = '@' in key && qrVpa.containsMatchIn(key)
            if (qr) return MerchantHit(cleaned.takeIf { !it.matches(Regex("(?i)^(paytmqr|q|bharatpe|mab).*")) } ?: "Local merchant (QR)", null)
            val looksName = nameLike.matches(cleaned) && !merchantWords.containsMatchIn(cleaned) && !corporateNoise.containsMatchIn(cleaned.lowercase())
            if (!isP2m && (isP2p || vpaPerson || looksName)) return MerchantHit(cleaned, "other.p2p", true)
            val display = cleaned.replace(Regex("(?i)" + corporateNoise.pattern), " ").replace(Regex("\\s{2,}"), " ").trim().ifBlank { cleaned }
            return MerchantHit(display, null)
        }
        val scrubbed = body.lowercase().replace(Regex("toll[- ]?free|call\\s+\\S+|sms\\s+\\S+|visit\\s+\\S+|https?://\\S+"), " ")
        lookupDictionary(scrubbed)?.let { return it }
        return null
    }
}
