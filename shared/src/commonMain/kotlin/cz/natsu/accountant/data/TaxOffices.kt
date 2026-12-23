package cz.natsu.accountant.data

/** Úřady pro daňové přiznání a přehled pro ČSSZ (číselníky pracufo z EPO a C_COKR z ČSSZ, stav 12/2026). */
object TaxOffices {
    /** kód územního pracoviště, kód finančního úřadu, místo */
    private const val TAX = "2103,452,Benešov|2104,452,Beroun|3006,461,Blansko|3007,461,Boskovice|2105,452,Brandýs nad Labem - Stará Boleslav|3001,461,Brno I|3002,461,Brno II|" +
        "3003,461,Brno III|3004,461,Brno IV|3005,461,Brno-venkov|3205,463,Bruntál|3008,461,Břeclav|2106,452,Čáslav|2602,457,Česká Lípa|" +
        "2201,453,České Budějovice|2203,453,Český Krumlov|2503,456,Děčín|2305,454,Domažlice|3207,463,Frýdek-Místek|2403,455,Cheb|2504,456,Chomutov|" +
        "2804,459,Chrudim|3210,463,Havířov|2903,460,Havlíčkův Brod|3010,461,Hodonín|2109,452,Hořovice|2701,458,Hradec Králové|3102,462,Hranice|" +
        "3011,461,Hustopeče|2604,457,Jablonec nad Nisou|3103,462,Jeseník|2707,458,Jičín|2901,460,Jihlava|2205,453,Jindřichův Hradec|2505,456,Kadaň|" +
        "2401,455,Karlovy Vary|3212,463,Karviná|2110,452,Kladno|2308,454,Klatovy|2111,452,Kolín|3213,463,Kopřivnice|2112,452,Kralupy nad Vltavou|3214,463,Krnov|" +
        "3304,464,Kroměříž|2113,452,Kutná Hora|3013,461,Kyjov|2601,457,Liberec|2507,456,Litoměřice|2509,456,Louny|2114,452,Mělník|2115,452,Mladá Boleslav|" +
        "2510,456,Most|2709,458,Náchod|3215,463,Nový Jičín|2118,452,Nymburk|3101,462,Olomouc|3216,463,Opava|3201,463,Ostrava I|3202,463,Ostrava II|" +
        "3203,463,Ostrava III|3306,464,Otrokovice|2801,459,Pardubice|2910,460,Pelhřimov|2208,453,Písek|2301,454,Plzeň|2303,454,Plzeň-jih|2302,454,Plzeň-sever|" +
        "2119,452,Poděbrady|2209,453,Prachatice|2001,451,Praha 1|2002,451,Praha 2|2003,451,Praha 3|2004,451,Praha 4|2005,451,Praha 5|2006,451,Praha 6|" +
        "2007,451,Praha 7|2008,451,Praha 8|2009,451,Praha 9|2010,451,Praha 10|2011,451,Praha-Jižní Město|2012,451,Praha-Modřany|2101,452,Praha-východ|" +
        "2102,452,Praha-západ|3106,462,Prostějov|3107,462,Přerov|2120,452,Příbram|2121,452,Rakovník|2312,454,Rokycany|2512,456,Roudnice nad Labem|" +
        "3307,464,Rožnov pod Radhoštěm|2513,456,Rumburk|2712,458,Rychnov nad Kněžnou|2122,452,Říčany|2607,457,Semily|2124,452,Slaný|2407,455,Sokolov|" +
        "2211,453,Strakonice|2808,459,Svitavy|3108,462,Šternberk|3109,462,Šumperk|2313,454,Tachov|2212,453,Tábor|2514,456,Teplice|2713,458,Trutnov|" +
        "2912,460,Třebíč|3218,463,Třinec|2609,457,Turnov|3309,464,Uherské Hradiště|3308,464,Uherský Brod|2501,456,Ústí nad Labem|2809,459,Ústí nad Orlicí|" +
        "3310,464,Valašské Meziříčí|2913,460,Velké Meziříčí|3018,461,Veselí nad Moravou|2125,452,Vlašim|3312,464,Vsetín|2810,459,Vysoké Mýto|3019,461,Vyškov|" +
        "3110,462,Zábřeh|3301,464,Zlín|3020,461,Znojmo|2811,459,Žamberk|2515,456,Žatec|2914,460,Žďár nad Sázavou"
    /** kód správy sociálního zabezpečení, okres */
    private const val SOCIAL = "220,Benešov|221,Beroun|771,Blansko|772,Brno|773,Brno-venkov|885,Bruntál|774,Břeclav|550,Česká Lípa|332,České Budějovice|333,Český Krumlov|551,Děčín|" +
        "440,Domažlice|886,Frýdek-Místek|441,Cheb|552,Chomutov|662,Chrudim|660,Havlíčkův Brod|776,Hodonín|661,Hradec Králové|553,Jablonec nad Nisou|884,Jeseník|" +
        "663,Jičín|777,Jihlava|334,Jindřichův Hradec|442,Karlovy Vary|887,Karviná|222,Kladno|443,Klatovy|223,Kolín|778,Kroměříž|224,Kutná Hora|554,Liberec|" +
        "555,Litoměřice|556,Louny|225,Mělník|226,Mladá Boleslav|557,Most|664,Náchod|888,Nový Jičín|227,Nymburk|889,Olomouc|890,Opava|891,Ostrava|665,Pardubice|" +
        "335,Pelhřimov|336,Písek|445,Plzeň-jih|444,Plzeň-město|446,Plzeň-sever|337,Prachatice|111,Praha 1|112,Praha 2|113,Praha 3|114,Praha 4|115,Praha 5|" +
        "116,Praha 6|117,Praha 7|118,Praha 8|119,Praha 9|110,Praha 10|121,Praha 5 - Jihozápadní Město|123,Praha 4 - Jižní Město|122,Praha 4 - Modřany|" +
        "228,Praha-východ|229,Praha-západ|779,Prostějov|892,Přerov|230,Příbram|231,Rakovník|447,Rokycany|666,Rychnov nad Kněžnou|667,Semily|448,Sokolov|" +
        "338,Strakonice|668,Svitavy|893,Šumperk|449,Tachov|339,Tábor|558,Teplice|669,Trutnov|780,Třebíč|781,Uherské Hradiště|559,Ústí nad Labem|" +
        "670,Ústí nad Orlicí|894,Vsetín|782,Vyškov|775,Zlín|783,Znojmo|784,Žďár nad Sázavou"

    private val tax = TAX.split('|').map { it.split(',') }
    val taxOffices: List<Pair<String, String>> = tax.map { it[0] to it[2] }
    val socialOffices: List<Pair<String, String>> = SOCIAL.split('|').map { it.split(',') }.map { it[0] to it[1] }

    /** Finanční úřad (kraj), pod který pracoviště patří. */
    fun taxAuthority(office: String): String? = tax.firstOrNull { it[0] == office }?.get(1)
}
