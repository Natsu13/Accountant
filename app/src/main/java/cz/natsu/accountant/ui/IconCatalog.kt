package cz.natsu.accountant.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.Normalizer

/** Ikona s klíčem (ukládá se do DB) a slovy pro hledání (česky i anglicky). */
data class IconEntry(val key: String, val vector: ImageVector, val words: String)

object IconCatalog {
    val all: List<IconEntry> = listOf(
        // Peníze a účty
        IconEntry("bank", Icons.Default.AccountBalance, "banka bank účet"),
        IconEntry("cash", Icons.Default.Payments, "hotovost cash peníze bankovky"),
        IconEntry("savings", Icons.Default.Savings, "spoření prasátko savings"),
        IconEntry("invest", Icons.AutoMirrored.Filled.ShowChart, "investice graf akcie chart"),
        IconEntry("crypto", Icons.Default.CurrencyBitcoin, "krypto bitcoin crypto"),
        IconEntry("card", Icons.Default.CreditCard, "karta kreditní debetní card"),
        IconEntry("meal", Icons.Default.Restaurant, "stravenky jídlo restaurace meal"),
        IconEntry("other", Icons.Default.AccountBalanceWallet, "peněženka jiné wallet"),
        IconEntry("wallet", Icons.Default.Wallet, "peněženka wallet"),
        IconEntry("euro", Icons.Default.Euro, "euro měna"),
        IconEntry("dollar", Icons.Default.AttachMoney, "dolar peníze money"),
        IconEntry("yen", Icons.Default.CurrencyYen, "jen japonsko yen"),
        IconEntry("pound", Icons.Default.CurrencyPound, "libra pound"),
        IconEntry("exchange", Icons.Default.CurrencyExchange, "směna kurz exchange"),
        IconEntry("coins", Icons.Default.MonetizationOn, "mince peníze coin"),
        IconEntry("paid", Icons.Default.Paid, "zaplaceno peníze paid"),
        IconEntry("receipt", Icons.AutoMirrored.Filled.ReceiptLong, "účtenka faktura receipt"),
        IconEntry("request", Icons.Default.RequestQuote, "faktura nabídka quote"),
        IconEntry("trendup", Icons.AutoMirrored.Filled.TrendingUp, "růst zisk trend"),
        IconEntry("trenddown", Icons.AutoMirrored.Filled.TrendingDown, "pokles ztráta trend"),
        IconEntry("pie", Icons.Default.PieChart, "koláč graf pie"),
        IconEntry("diamond", Icons.Default.Diamond, "diamant šperk drahé"),
        IconEntry("gold", Icons.Default.WorkspacePremium, "zlato prémie medaile"),
        IconEntry("safe", Icons.Default.Lock, "trezor zámek lock"),
        IconEntry("qr", Icons.Default.QrCode, "qr platba kód"),
        IconEntry("pos", Icons.Default.PointOfSale, "terminál pokladna pos"),
        IconEntry("contactless", Icons.Default.Contactless, "bezkontaktní platba nfc"),
        // Domov a bydlení
        IconEntry("home", Icons.Default.Home, "domov dům byt home"),
        IconEntry("house", Icons.Default.House, "dům house"),
        IconEntry("apartment", Icons.Default.Apartment, "byt panelák apartment"),
        IconEntry("key", Icons.Default.Key, "klíč nájem key"),
        IconEntry("bolt", Icons.Default.Bolt, "elektřina energie proud"),
        IconEntry("water", Icons.Default.WaterDrop, "voda water"),
        IconEntry("fire", Icons.Default.LocalFireDepartment, "plyn teplo oheň"),
        IconEntry("wifi", Icons.Default.Wifi, "internet wifi"),
        IconEntry("tv", Icons.Default.Tv, "televize tv"),
        IconEntry("chair", Icons.Default.Chair, "nábytek židle"),
        IconEntry("bed", Icons.Default.Bed, "postel spaní hotel"),
        IconEntry("build", Icons.Default.Build, "oprava nářadí servis"),
        IconEntry("clean", Icons.Default.CleaningServices, "úklid drogerie"),
        IconEntry("laundry", Icons.Default.LocalLaundryService, "prádlo pračka"),
        IconEntry("garden", Icons.Default.Yard, "zahrada"),
        // Doprava a cestování
        IconEntry("car", Icons.Default.DirectionsCar, "auto car"),
        IconEntry("fuel", Icons.Default.LocalGasStation, "benzín palivo tankování"),
        IconEntry("bus", Icons.Default.DirectionsBus, "autobus mhd bus"),
        IconEntry("train", Icons.Default.Train, "vlak train"),
        IconEntry("tram", Icons.Default.Tram, "tramvaj"),
        IconEntry("subway", Icons.Default.Subway, "metro"),
        IconEntry("bike", Icons.Default.DirectionsBike, "kolo bike"),
        IconEntry("moto", Icons.Default.TwoWheeler, "motorka skútr"),
        IconEntry("taxi", Icons.Default.LocalTaxi, "taxi uber"),
        IconEntry("parking", Icons.Default.LocalParking, "parkování"),
        IconEntry("travel", Icons.Default.Flight, "let letadlo cestování dovolená"),
        IconEntry("luggage", Icons.Default.Luggage, "kufr dovolená"),
        IconEntry("hotel", Icons.Default.Hotel, "hotel ubytování"),
        IconEntry("beach", Icons.Default.BeachAccess, "pláž dovolená moře"),
        IconEntry("map", Icons.Default.Map, "mapa výlet"),
        IconEntry("public", Icons.Default.Public, "svět zahraničí"),
        // Jídlo a nákupy
        IconEntry("shop", Icons.Default.ShoppingCart, "nákup košík obchod"),
        IconEntry("bag", Icons.Default.ShoppingBag, "taška nákup"),
        IconEntry("store", Icons.Default.Store, "obchod prodejna"),
        IconEntry("grocery", Icons.Default.LocalGroceryStore, "potraviny supermarket"),
        IconEntry("cafe", Icons.Default.LocalCafe, "kafe kavárna"),
        IconEntry("bar", Icons.Default.LocalBar, "bar alkohol pití"),
        IconEntry("pizza", Icons.Default.LocalPizza, "pizza"),
        IconEntry("fastfood", Icons.Default.Fastfood, "fastfood burger"),
        IconEntry("bakery", Icons.Default.BakeryDining, "pekárna pečivo"),
        IconEntry("icecream", Icons.Default.Icecream, "zmrzlina"),
        IconEntry("cake", Icons.Default.Cake, "dort narozeniny"),
        IconEntry("cloth", Icons.Default.Checkroom, "oblečení móda"),
        IconEntry("gift", Icons.Default.CardGiftcard, "dárek gift"),
        IconEntry("redeem", Icons.Default.Redeem, "dárek poukaz"),
        IconEntry("offer", Icons.Default.LocalOffer, "sleva akce štítek"),
        // Práce a vzdělání
        IconEntry("work", Icons.Default.Work, "práce zaměstnání"),
        IconEntry("business", Icons.Default.Business, "firma budova"),
        IconEntry("school", Icons.Default.School, "škola studium"),
        IconEntry("book", Icons.Default.MenuBook, "kniha čtení"),
        IconEntry("laptop", Icons.Default.Laptop, "notebook počítač"),
        IconEntry("computer", Icons.Default.Computer, "počítač pc"),
        IconEntry("phone", Icons.Default.PhoneAndroid, "telefon mobil"),
        IconEntry("call", Icons.Default.Call, "volání tarif"),
        IconEntry("print", Icons.Default.Print, "tisk tiskárna"),
        IconEntry("science", Icons.Default.Science, "věda laboratoř"),
        IconEntry("engineering", Icons.Default.Engineering, "inženýr technik"),
        IconEntry("handshake", Icons.Default.Handshake, "dohoda obchod dluh"),
        // Zdraví a sport
        IconEntry("health", Icons.Default.LocalHospital, "zdraví nemocnice doktor"),
        IconEntry("pharmacy", Icons.Default.LocalPharmacy, "lékárna léky"),
        IconEntry("medication", Icons.Default.Medication, "léky prášky"),
        IconEntry("heart", Icons.Default.Favorite, "srdce oblíbené láska"),
        IconEntry("fitness", Icons.Default.FitnessCenter, "posilovna fitness"),
        IconEntry("run", Icons.Default.DirectionsRun, "běh sport"),
        IconEntry("soccer", Icons.Default.SportsSoccer, "fotbal sport"),
        IconEntry("spa", Icons.Default.Spa, "wellness spa"),
        IconEntry("baby", Icons.Default.ChildCare, "dítě děti"),
        IconEntry("pets", Icons.Default.Pets, "zvíře pes kočka"),
        // Zábava
        IconEntry("game", Icons.Default.SportsEsports, "hry gaming"),
        IconEntry("movie", Icons.Default.Movie, "kino film"),
        IconEntry("music", Icons.Default.MusicNote, "hudba"),
        IconEntry("headphones", Icons.Default.Headphones, "sluchátka hudba"),
        IconEntry("camera", Icons.Default.PhotoCamera, "foto fotoaparát"),
        IconEntry("theater", Icons.Default.TheaterComedy, "divadlo"),
        IconEntry("celebration", Icons.Default.Celebration, "oslava párty"),
        IconEntry("casino", Icons.Default.Casino, "kasino kostky hazard"),
        IconEntry("subscription", Icons.Default.Subscriptions, "předplatné streaming"),
        IconEntry("cloud", Icons.Default.Cloud, "cloud úložiště"),
        // Lidé a ostatní
        IconEntry("person", Icons.Default.Person, "osoba člověk"),
        IconEntry("people", Icons.Default.People, "lidé skupina"),
        IconEntry("family", Icons.Default.FamilyRestroom, "rodina"),
        IconEntry("church", Icons.Default.Church, "kostel charita"),
        IconEntry("volunteer", Icons.Default.VolunteerActivism, "dar charita"),
        IconEntry("gavel", Icons.Default.Gavel, "soud pokuta úřad"),
        IconEntry("policy", Icons.Default.Policy, "pojištění pojistka"),
        IconEntry("shield", Icons.Default.Shield, "ochrana pojištění"),
        IconEntry("tax", Icons.Default.AccountBalance, "daně stát úřad"),
        IconEntry("mail", Icons.Default.Mail, "pošta dopis"),
        IconEntry("calendar", Icons.Default.CalendarMonth, "kalendář měsíc"),
        IconEntry("event", Icons.Default.Event, "událost termín"),
        IconEntry("alarm", Icons.Default.Alarm, "budík upozornění"),
        IconEntry("lock", Icons.Default.Lock, "zámek tajné"),
        IconEntry("star", Icons.Default.Star, "hvězda oblíbené"),
        IconEntry("flag", Icons.Default.Flag, "vlajka cíl"),
        IconEntry("label", Icons.Default.Label, "štítek"),
        IconEntry("eco", Icons.Default.Eco, "eko příroda list"),
        IconEntry("recycle", Icons.Default.Recycling, "recyklace odpad"),
        IconEntry("smoke", Icons.Default.SmokingRooms, "cigarety kouření"),
        IconEntry("inventory", Icons.Default.Inventory2, "krabice balík zásilka"),
        IconEntry("shipping", Icons.Default.LocalShipping, "doprava zásilka kurýr"),
    )

    private val byKey = all.associateBy { it.key }

    fun icon(key: String?): ImageVector = byKey[key]?.vector ?: Icons.Default.AccountBalanceWallet

    private fun norm(s: String) =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    fun search(query: String): List<IconEntry> {
        val q = norm(query.trim())
        if (q.isEmpty()) return all
        return all.filter { norm(it.words).contains(q) || it.key.contains(q) }
    }
}
