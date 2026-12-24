package cz.natsu.accountant.data

/** Zabudovaná pravidla pro daně za rok 2026: částky, vzorce výpočtu a šablony souborů. Všechno jde pro každý rok přepsat na webu ([TaxYear]). */
object TaxRules {
    const val YEAR = 2026
    /** Částka nebo vzorec. */
    class Def(val name: String, val label: String, val group: String, val formula: String)
    /** Údaj, který jde použít ve vzorcích a šablonách; [list] = položka seznamu. */
    class Input(val name: String, val label: String, val list: String = "")

    val FILES = listOf("dpf" to "Přiznání k dani z příjmů", "cssz" to "Přehled pro ČSSZ", "dph" to "Přiznání k DPH", "kh" to "Kontrolní hlášení")

    /** Částky vyhlašované každý rok. */
    val AMOUNTS: List<Def> = buildList {
        fun g(group: String, vararg d: Triple<String, String, String>) = d.forEach { add(Def(it.first, it.second, group, it.third)) }
        g("Mzdy", Triple("mzda", "Průměrná mzda (nařízení vlády, pro pojistné)", "48967"), Triple("mzdaPristi", "Průměrná mzda v dalším roce", "51663"), Triple("minMzda", "Minimální mzda", "22400"))
        g("Daň z příjmů", Triple("sazbaDane", "Sazba daně", "15%"), Triple("sazbaDane2", "Vyšší sazba daně", "23%"), Triple("hraniceDane", "Od jakého základu platí vyšší sazba", "36*mzda"),
            Triple("stropVydaju", "Příjmy, ze kterých jdou nejvýš uplatnit výdaje procentem", "2000000"), Triple("limitPenze", "Penzijní a životní pojištění, investice, péče: nejvýš", "48000"),
            Triple("limitUroky", "Úroky z bydlení: nejvýš za rok", "150000"), Triple("limitUrokyStare", "Úroky, bydlení pořízené před rokem 2021", "300000"))
        g("Slevy na dani", Triple("kcPoplatnik", "Základní sleva za rok", "30840"), Triple("kcManzel", "Manžel/ka za měsíc", "2070"), Triple("prijemManzel", "Manžel/ka: nejvyšší vlastní příjem", "68000"),
            Triple("kcInv12", "Invalidita 1. a 2. stupně za měsíc", "210"), Triple("kcInv3", "Invalidita 3. stupně za měsíc", "420"), Triple("kcZtp", "Průkaz ZTP/P za měsíc", "1345"),
            Triple("kcDite1", "První dítě za měsíc", "1267"), Triple("kcDite2", "Druhé dítě za měsíc", "1860"), Triple("kcDite3", "Třetí a další dítě za měsíc", "2320"),
            Triple("bonusPrijem", "Příjem potřebný pro daňový bonus", "6*minMzda"))
        g("Sociální pojištění", Triple("zakladSoc", "Vyměřovací základ ze zisku", "55%"), Triple("sazbaSoc", "Sazba", "29,2%"), Triple("minHlavni", "Minimální základ za měsíc, hlavní činnost", "nahoru(mzda*35%)"),
            Triple("minNovy", "Minimální základ, začínající podnikatel", "nahoru(mzda*25%)"), Triple("minVedlejsi", "Minimální základ, vedlejší činnost", "nahoru(mzda*11%)"),
            Triple("rozhodna", "Rozhodný zisk u vedlejší činnosti", "nahoru(mzda*2,4)"), Triple("rozhodnaMesic", "Snížení rozhodného zisku za měsíc bez vedlejší činnosti", "nahoru(rozhodna/12)"),
            Triple("maxSoc", "Nejvyšší základ za rok", "48*mzda"), Triple("sazbaNemoc", "Sazba nemocenského pojištění", "2,7%"), Triple("nemocMin", "Nemocenské pojištění nejméně", "270"), Triple("nemocMax", "Nemocenské pojištění nejvýš", "nahoru(4*mzda*sazbaNemoc)"),
            Triple("minHlavniPristi", "Další rok: minimální základ, hlavní činnost", "nahoru(mzdaPristi*35%)"), Triple("minNovyPristi", "Další rok: začínající podnikatel", "nahoru(mzdaPristi*25%)"),
            Triple("minVedlejsiPristi", "Další rok: vedlejší činnost", "nahoru(mzdaPristi*11%)"), Triple("maxZaklad", "Další rok: nejvyšší základ za měsíc", "4*mzdaPristi"))
        g("Zdravotní pojištění", Triple("zakladZp", "Vyměřovací základ ze zisku", "50%"), Triple("sazbaZp", "Sazba", "13,5%"), Triple("minZakladZp", "Minimální základ za měsíc", "mzda*50%"),
            Triple("minZalohaZp", "Další rok: nejnižší měsíční záloha", "nahoru(mzdaPristi*50%*sazbaZp)"))
    }

    /** Kroky výpočtu daně a pojistného. */
    val STEPS: List<Def> = buildList {
        fun g(group: String, vararg d: Triple<String, String, String>) = d.forEach { add(Def(it.first, it.second, group, it.third)) }
        g("Podnikání", Triple("prijmy", "Příjmy z podnikání", "kdyz(prazdne(prijmyRucne); prijmyApp; prijmyRucne)"),
            Triple("vydajeAuto", "Výdaje spočítané aplikací", "kdyz(procento>0; nahoru(min(max(prijmy; 0); stropVydaju)*procento%); vydajeApp)"),
            Triple("vydaje", "Výdaje", "kdyz(prazdne(vydajeRucne); vydajeAuto; vydajeRucne)"), Triple("zisk", "Zisk z podnikání", "prijmy-vydaje"))
        g("Výpočet daně", Triple("zakladDane", "Základ daně", "zamPrijem+max(zisk; 0)"), Triple("ztrataPouzita", "Využitá ztráta z minulých let", "min(ztrata; max(zisk; 0))"),
            Triple("penze", "Penzijní a životní pojištění, investice, péče", "penzijni+zivotni+dip+pece"), Triple("odecty", "Odečty celkem", "dary+uroky+penze"),
            Triple("snizeny", "Snížený základ", "max(zakladDane-ztrataPouzita-odecty; 0)"), Triple("zaokrouhleny", "Zaokrouhlený základ", "dolu(snizeny; 100)"),
            Triple("danPresne", "Daň na haléře", "min(zaokrouhleny; hraniceDane)*sazbaDane+max(zaokrouhleny-hraniceDane; 0)*sazbaDane2"), Triple("dan", "Daň", "nahoru(danPresne)"),
            Triple("slevaManzel", "Sleva na manžela/ku", "manzel*kcManzel*kdyz(manzelZtp; 2; 1)"), Triple("slevaInv12", "Sleva na invaliditu 1. a 2. stupně", "inv12*kcInv12"),
            Triple("slevaInv3", "Sleva na invaliditu 3. stupně", "inv3*kcInv3"), Triple("slevaZtp", "Sleva na průkaz ZTP/P", "ztp*kcZtp"),
            Triple("slevy", "Slevy celkem", "kcPoplatnik+slevaManzel+slevaInv12+slevaInv3+slevaZtp"), Triple("poSlevach", "Daň po slevách", "max(dan-slevy; 0)"),
            Triple("slevaDeti", "Nárok na slevu na děti", "soucet(deti; dMesice*kdyz(dPoradi=1; kcDite1; dPoradi=2; kcDite2; dPoradi=3; kcDite3; 0)*kdyz(dZtp; 2; 1))"),
            Triple("slevaDetiPouzita", "Využitá sleva na děti", "min(slevaDeti; poSlevach)"), Triple("danPoDetech", "Daň po slevě na děti", "poSlevach-slevaDetiPouzita"),
            Triple("bonusNarok", "Příjem stačí na daňový bonus", "zamPrijem+prijmy>=bonusPrijem"), Triple("bonus", "Daňový bonus", "kdyz(bonusNarok a slevaDeti-slevaDetiPouzita>=100; slevaDeti-slevaDetiPouzita; 0)"),
            Triple("danPoBonusu", "Daň po bonusu", "max(danPoDetech-bonus; 0)"), Triple("bonusZbyva", "Bonus po odečtení daně", "max(bonus-danPoDetech; 0)"),
            Triple("doplatekDan", "Doplatek daně (minus = přeplatek)", "danPoBonusu-bonusZbyva-zamZalohy-zalohyDan+zamBonusy"))
        g("Výpočet sociálního pojištění", Triple("ziskPlus", "Zisk, při ztrátě nula", "max(zisk; 0)"), Triple("mesice", "Měsíce podnikání", "hlavni+vedlejsi"),
            Triple("vedlejsiUcast", "Z vedlejší činnosti se platí", "vedlejsi>0 a (ziskPlus*vedlejsi>=(rozhodna-rozhodnaMesic*(12-vedlejsi))*mesice nebo prihlaska)"),
            Triple("minMesic", "Minimální základ za měsíc", "kdyz(zacatek; minNovy; minHlavni)"), Triple("vypHlavni", "Základ z hlavní činnosti", "kdyz(hlavni>0; nahoru(ziskPlus*hlavni*zakladSoc/mesice); 0)"),
            Triple("vypVedlejsi", "Základ z vedlejší činnosti", "kdyz(vedlejsiUcast; nahoru(ziskPlus*vedlejsi*zakladSoc/mesice); 0)"), Triple("minZaHlavni", "Minimum za hlavní činnost", "minMesic*hlavni"),
            Triple("minZaVedlejsi", "Minimum za vedlejší činnost", "kdyz(vedlejsiUcast; minVedlejsi*vedlejsi; 0)"),
            Triple("vymer", "Vyměřovací základ", "min(maxSoc; kdyz(hlavni>0 a vedlejsi>0; max(vypHlavni+vypVedlejsi; minZaHlavni+minZaVedlejsi; minZaHlavni+vypVedlejsi); hlavni>0; max(vypHlavni; minZaHlavni); max(vypVedlejsi; minZaVedlejsi)))"),
            Triple("vlastni", "Vyměřovací základ po odečtení zaměstnání", "kdyz(vymer+zamVz<=maxSoc; vymer; max(maxSoc-zamVz; 0))"), Triple("pojistne", "Pojistné", "nahoru(vlastni*sazbaSoc)"),
            Triple("doplatekSoc", "Doplatek pojistného (minus = přeplatek)", "pojistne-zalohySoc"),
            Triple("dalsiZaklad", "Základ pro nové zálohy", "kdyz(dalsiCinnost='V' a ne vedlejsiUcast nebo mesice=0; 0; min(maxZaklad; max(nahoru(ziskPlus*zakladSoc/mesice); kdyz(dalsiCinnost='V'; minVedlejsiPristi; zacatek; minNovyPristi; minHlavniPristi))))"),
            Triple("dalsiZaloha", "Nová měsíční záloha", "kdyz(pristiPausal; 0; nahoru(dalsiZaklad*sazbaSoc))"),
            Triple("nemocenske", "Nemocenské pojištění za měsíc", "kdyz(mesice<4; 0; min(nemocMax; max(nemocMin; kdyz(vymer>vlastni; nahoru(nahoru(vymer/mesice)*sazbaNemoc); nahoru(vymer*sazbaNemoc/mesice)))))"))
        g("Výpočet zdravotního pojištění", Triple("zpVlastni", "Základ ze zisku", "kdyz(mesice=0; 0; nahoru(ziskPlus*zakladZp*mesiceZp/mesice; 0,01))"), Triple("zpMinimalni", "Minimální základ", "minZakladZp*mesiceMinimum"),
            Triple("zpZaklad", "Vyměřovací základ", "max(zpVlastni; zpMinimalni)"), Triple("pojistneZp", "Pojistné", "nahoru(zpZaklad*sazbaZp)"), Triple("doplatekZp", "Doplatek (minus = přeplatek)", "pojistneZp-zalohyZp"),
            Triple("dalsiZalohaZp", "Nová měsíční záloha", "kdyz(pristiPausal nebo dalsiCinnost<>'H' nebo mesice=0; 0; max(nahoru(ziskPlus*zakladZp*sazbaZp/mesice); minZalohaZp))"))
    }

    val VAT_STEPS: List<Def> = listOf(
        Def("danVystup", "Daň na výstupu (ř. 62)", "Výpočet DPH", "r1dan+r2dan+r3dan+r4dan+r5dan+r6dan+r7dan+r8dan+r10dan+r11dan+r12dan+r13dan"),
        Def("odpocet", "Odpočet (ř. 63)", "Výpočet DPH", "r40dan+r41dan+r43dan+r44dan"),
        Def("vysledekDph", "K zaplacení (minus = nadměrný odpočet)", "Výpočet DPH", "danVystup-odpocet"))

    internal fun values(vat: Boolean) = if (vat) VAT_STEPS else AMOUNTS + STEPS

    /** Vyplněné a zjištěné údaje v Přiznání a pojištění. */
    val INPUTS: List<Input> = listOf("rok" to "Rok", "dnes" to "Den vytvoření (RRRR-MM-DD)", "jmeno" to "Jméno", "prijmeni" to "Příjmení", "titul" to "Titul", "rc" to "Rodné číslo", "narozeni" to "Datum narození (RRRR-MM-DD)",
        "ulice" to "Ulice", "cp" to "Číslo popisné", "co" to "Číslo orientační", "psc" to "PSČ", "obec" to "Obec", "telefon" to "Telefon", "email" to "E-mail", "fu" to "Finanční úřad: pracoviště", "fuKraj" to "Finanční úřad: kraj",
        "nace" to "Kód činnosti CZ-NACE", "ossz" to "Správa sociálního zabezpečení", "vs" to "Variabilní symbol ČSSZ", "zp" to "Kód zdravotní pojišťovny", "procento" to "Výdaje procentem (0 = skutečné)",
        "prijmyApp" to "Příjmy z aplikace", "vydajeApp" to "Skutečné výdaje z aplikace", "prijmyRucne" to "Příjmy zadané ručně", "vydajeRucne" to "Výdaje zadané ručně",
        "hlavni" to "Měsíce hlavní činnosti", "vedlejsi" to "Měsíce vedlejší činnosti", "zacatek" to "Začínající podnikatel", "prihlaska" to "Dobrovolná přihláška k důchodovému pojištění",
        "zam" to "Vedlejší: zaměstnání", "duchod" to "Vedlejší: důchod", "pdite" to "Vedlejší: péče o dítě", "ppm" to "Vedlejší: mateřská", "peceOsoba" to "Vedlejší: péče o závislou osobu", "ndite" to "Vedlejší: studium",
        "zalohyDan" to "Zálohy na daň", "zalohySoc" to "Zálohy na sociální pojištění", "zalohyZp" to "Zálohy na zdravotní pojištění", "mesiceZp" to "Měsíce u zdravotní pojišťovny", "mesiceMinimum" to "Měsíce s minimem u zdravotní",
        "zamPrijem" to "Příjmy ze zaměstnání", "zamZalohy" to "Sražené zálohy ze zaměstnání", "zamBonusy" to "Vyplacené bonusy", "zamVz" to "Vyměřovací základ ze zaměstnání",
        "dary" to "Dary", "uroky" to "Úroky z bydlení", "urokyMesice" to "Měsíce placení úroků", "urokyStare" to "Bydlení před rokem 2021", "penzijni" to "Penzijní spoření", "zivotni" to "Životní pojištění", "dip" to "Dlouhodobý investiční produkt",
        "pece" to "Pojištění dlouhodobé péče", "ztrata" to "Ztráta z minulých let", "manzel" to "Manžel/ka: měsíce", "manzelJmeno" to "Manžel/ka: jméno", "manzelPrijmeni" to "Manžel/ka: příjmení", "manzelRc" to "Manžel/ka: rodné číslo",
        "manzelZtp" to "Manžel/ka: ZTP/P", "inv12" to "Invalidita 1. a 2. stupně: měsíce", "inv3" to "Invalidita 3. stupně: měsíce", "ztp" to "ZTP/P: měsíce",
        "dalsiCinnost" to "Činnost v dalším roce (H, V)", "pristiPausal" to "Další rok v paušální dani", "preplatek" to "Přeplatek: U = vrátit na účet", "ucetPred" to "Účet: předčíslí", "ucetCislo" to "Účet: číslo", "ucetBanka" to "Účet: kód banky",
    ).map { Input(it.first, it.second) } + (1..13).map { Input("hl$it", if (it == 13) "Hlavní činnost celý rok (A)" else "Hlavní činnost v $it. měsíci (A)") } +
        (1..13).map { Input("ve$it", if (it == 13) "Vedlejší činnost celý rok (A)" else "Vedlejší činnost v $it. měsíci (A)") } +
        listOf("poradi" to "Pořadí položky", "dJmeno" to "Dítě: jméno", "dPrijmeni" to "Dítě: příjmení", "dRc" to "Dítě: rodné číslo", "dPoradi" to "Dítě: uplatnit jako (1, 2, 3, 0 = ne)", "dMesice" to "Dítě: měsíce", "dZtp" to "Dítě: ZTP/P").map { Input(it.first, it.second, "deti") }

    /** Údaje pro přiznání k DPH a kontrolní hlášení. */
    val VAT_INPUTS: List<Input> = run {
        val rows = listOf(1 to "prodej 21 %", 2 to "prodej 12 %", 3 to "zboží z EU 21 %", 4 to "zboží z EU 12 %", 5 to "služby z EU 21 %", 6 to "služby z EU 12 %", 7 to "dovoz 21 %", 8 to "dovoz 12 %",
            10 to "přenesená daň 21 %", 11 to "přenesená daň 12 %", 12 to "ostatní z ciziny 21 %", 13 to "ostatní z ciziny 12 %", 20 to "zboží do EU", 21 to "služby do EU", 22 to "vývoz", 25 to "přenesená daň, dodavatel",
            26 to "ostatní s nárokem na odpočet", 40 to "odpočet 21 %", 41 to "odpočet 12 %", 43 to "odpočet přiznané daně 21 %", 44 to "odpočet přiznané daně 12 %")
        INPUTS.filter { it.name in setOf("rok", "jmeno", "prijmeni", "titul", "ulice", "cp", "co", "psc", "obec", "telefon", "email", "fu", "fuKraj", "nace") } +
            listOf(Input("mesic", "Měsíc (prázdné u čtvrtletí)"), Input("ctvrt", "Čtvrtletí (prázdné u měsíce)"), Input("dnes", "Den vytvoření (DD.MM.RRRR)"), Input("dic", "Tvoje DIČ bez CZ"), Input("platce", "Plátce DPH"),
                Input("cast1", "Je něco v ř. 1–13"), Input("cast2", "Je něco v ř. 20–26"), Input("cast4", "Je něco v ř. 40–45")) +
            rows.flatMap { (n, l) -> listOfNotNull(Input("r${n}zaklad", "ř. $n základ: $l"), Input("r${n}dan", "ř. $n daň: $l").takeIf { n !in 20..26 }) } +
            VAT_LISTS.flatMap { (id, l) -> listOf("poradi" to "pořadí", "cislo" to "číslo dokladu", "datum" to "datum plnění", "dic" to "DIČ druhé strany bez kódu země", "stat" to "kód země", "kod" to "předmět plnění",
                "podil" to "podíl pro podnikání v %", "zaklad21" to "základ 21 %", "dan21" to "daň 21 %", "zaklad12" to "základ 12 %", "dan12" to "daň 12 %", "zaklad" to "základ celkem").map { Input(it.first, "$l: ${it.second}", id) } }
    }
    val VAT_LISTS get() = listOf("a1" to "A.1 přenesená daň, dodavatel", "a2" to "A.2 nákupy z ciziny", "a4" to "A.4 prodej nad 10 000 Kč", "a5" to "A.5 ostatní prodej",
        "b1" to "B.1 přenesená daň, odběratel", "b2" to "B.2 nákupy nad 10 000 Kč", "b3" to "B.3 ostatní nákupy")

    private const val DPF = """<?xml version="1.0" encoding="UTF-8"?>
<Pisemnost nazevSW="Accountant">
<DPFDP7 verzePis="01.01">
<VetaD dokument="DP7" k_uladis="DPF" rok="{rok}" dap_typ="B" c_ufo_cil="{fuKraj}" pln_moc="N" audit="N" zdobd_od="01.01.{rok}" zdobd_do="31.12.{rok}"
 da_slezap="{haleri(danPresne)}" da_celod13="{dan}" kc_dztrata="{nenula(max(-zisk; 0))}" kc_op15_1a="{kcPoplatnik}"
 m_vyzmanzl="{nenula(kdyz(manzelZtp; 0; manzel))}" kc_op15_1c="{nenula(kdyz(manzelZtp; 0; slevaManzel))}" m_manz="{nenula(kdyz(manzelZtp; manzel; 0))}" kc_manztpp="{nenula(kdyz(manzelZtp; slevaManzel; 0))}"
 m_cinvduch="{nenula(inv12)}" kc_op15_1d="{nenula(slevaInv12)}" m_invduch="{nenula(inv3)}" kc_op15_1e1="{nenula(slevaInv3)}" m_ztpp="{nenula(ztp)}" kc_op15_1e2="{nenula(slevaZtp)}"
 manz_jmeno="{kdyz(manzel>0; manzelJmeno; '')}" manz_prijmeni="{kdyz(manzel>0; manzelPrijmeni; '')}" manz_r_cislo="{kdyz(manzel>0; cislice(manzelRc); '')}"
 uhrn_slevy35ba="{slevy}" da_slevy35ba="{poSlevach}"
 m_deti="{nenula(soucet(deti; kdyz(dPoradi=1 a ne dZtp; dMesice; 0)))}" m_detiztpp="{nenula(soucet(deti; kdyz(dPoradi=1 a dZtp; dMesice; 0)))}"
 m_deti2="{nenula(soucet(deti; kdyz(dPoradi=2 a ne dZtp; dMesice; 0)))}" m_detiztpp2="{nenula(soucet(deti; kdyz(dPoradi=2 a dZtp; dMesice; 0)))}"
 m_deti3="{nenula(soucet(deti; kdyz(dPoradi=3 a ne dZtp; dMesice; 0)))}" m_detiztpp3="{nenula(soucet(deti; kdyz(dPoradi=3 a dZtp; dMesice; 0)))}"
 kc_dazvyhod="{nenula(slevaDeti)}" kc_slevy35c="{nenula(slevaDetiPouzita)}" da_slevy35c="{danPoDetech}" kc_dan_celk="{danPoDetech}"
 kc_danbonus="{nenula(bonus)}" kc_dan_po_db="{danPoBonusu}" kc_db_po_odpd="{nenula(bonusZbyva)}"
 kc_zalzavc="{nenula(zamZalohy)}" kc_zalpred="{nenula(zalohyDan)}" kc_vyplbonus="{nenula(zamBonusy)}" kc_zbyvpred="{doplatekDan}"/>
<VetaP rod_c="{cislice(rc)}" dic="{cislice(rc)}" prijmeni="{zkrat(prijmeni; 36)}" jmeno="{zkrat(jmeno; 30)}" titul="{zkrat(titul; 10)}" ulice="{zkrat(ulice; 38)}" c_pop="{zkrat(cislice(cp); 6)}" c_orient="{zkrat(co; 4)}"
 psc="{cislice(psc)}" naz_obce="{zkrat(obec; 48)}" k_stat="CZ" c_pracufo="{fu}" c_telef="{zkrat(telefon; 14)}" email="{zkrat(email; 255)}"/>
<VetaO kc_prij6="{nenula(zamPrijem)}" kc_zd6p="{nenula(zamPrijem)}" kc_zd6="{nenula(zamPrijem)}" kc_zd7="{zisk}" kc_uhrn="{zisk}" kc_zakldan23="{zakladDane}" kc_ztrata2="{nenula(ztrataPouzita)}" kc_zakldan="{zakladDane-ztrataPouzita}"/>
<VetaS kc_op15_8="{nenula(dary)}" kc_op28_5="{nenula(uroky)}" m_uroky="{nenula(kdyz(uroky>0; urokyMesice; 0))}" kc_op15_12="{nenula(penzijni)}" kc_op15_13="{nenula(zivotni)}" kc_op15_inpr="{nenula(dip)}" kc_op15_pece="{nenula(pece)}"
 kc_odcelk="{odecty}" kc_zdsniz="{snizeny}" kc_zdzaokr="{zaokrouhleny}" da_dan16="{haleri(danPresne)}"/>
<VetaA pro="deti" vyzdite_prijmeni="{zkrat(dPrijmeni; 36)}" vyzdite_jmeno="{zkrat(dJmeno; 36)}" vyzdite_r_cislo="{dRc}"
 vyzdite_pocmes="{kdyz(ne dZtp a dPoradi<>2 a dPoradi<>3; kdyz(dPoradi>0; dMesice; 0); '')}" vyzdite_pocmes2="{kdyz(ne dZtp a dPoradi=2; dMesice; '')}" vyzdite_pocmes3="{kdyz(ne dZtp a dPoradi=3; dMesice; '')}"
 vyzdite_ztpp="{kdyz(dZtp a dPoradi<>2 a dPoradi<>3; kdyz(dPoradi>0; dMesice; 0); '')}" vyzdite_ztpp2="{kdyz(dZtp a dPoradi=2; dMesice; '')}" vyzdite_ztpp3="{kdyz(dZtp a dPoradi=3; dMesice; '')}"/>
<VetaB priloha1="1" priloh_celk="1"/>
<VetaT kc_prij7="{prijmy}" kc_vyd7="{vydaje}" kc_hosp_rozd="{zisk}" kc_zd7p="{zisk}" vyd7proc="{kdyz(procento>0; 'A'; 'N')}" uc_soust="{kdyz(procento>0; ''; '1')}" c_nace="{cislice(nace)}" m_podnik="{mesice}"
 pr_sazba="{kdyz(procento>0; procento; '')}" pr_prij7="{prijmy}" pr_vyd7="{vydaje}" celk_pr_prij7="{prijmy}" celk_pr_vyd7="{vydaje}"/>
</DPFDP7>
</Pisemnost>
"""

    private val CSSZ = """<?xml version="1.0" encoding="UTF-8"?>
<OSVC xmlns="http://schemas.cssz.cz/OSVC{rok}" version="1.0">
<VENDOR productName="Accountant"/>
<prehledosvc for="prehledosvc" dep="{ossz}" vsdp="{cislice(vs)}" rok="{rok}" typ="N">
<client>
<name sur="{zkrat(prijmeni; 50)}" fir="{zkrat(jmeno; 50)}" tit="{zkrat(titul; 50)}"/>
<birth bno="{cislice(rc)}" den="{narozeni}"/>
<adr str="{zkrat(ulice; 50)}" num="{zkrat(spoj(cislice(cp); kdyz(prazdne(co); ''; spoj('/'; zkrat(co; 20)))); 12)}" pnu="{cislice(psc)}" cit="{zkrat(obec; 50)}" cnt="CZ"/>
<email>{zkrat(email; 250)}</email>
<tel>{zkrat(telefon; 33)}</tel>
<druc>{kdyz(hlavni>0 a vedlejsi>0; 'S'; hlavni>0; 'H'; 'V')}</druc>
<hlavc pokud="{hlavni>0}">${(1..13).joinToString("") { "<m$it>{!hl$it}</m$it>" }}</hlavc>
<vedc pokud="{vedlejsi>0}">${(1..13).joinToString("") { "<m$it>{!ve$it}</m$it>" }}${listOf("zam" to "zam", "duchod" to "duchod", "pdite" to "pdite", "ppm" to "ppm", "pece" to "peceOsoba", "ndite" to "ndite").joinToString("") { (e, v) -> "<$e pokud=\"{$v}\">A</$e>" }}</vedc>
<vzpm pokud="{zacatek a hlavni>0}">A</vzpm>
</client>
<pvv pri="{zisk}">
<mesc h="{!nenula(hlavni)}" v="{!nenula(vedlejsi)}"/>
<mesv h="{!nenula(hlavni)}" v="{!nenula(vedlejsi)}"/>
<mesp>{desetinne(ziskPlus/mesice)}</mesp>
<rdza h="{!kdyz(hlavni>0 a vedlejsi>0; desetinne(ziskPlus*hlavni/mesice); '')}" v="{!kdyz(hlavni>0 a vedlejsi>0; desetinne(ziskPlus*vedlejsi/mesice); '')}"/>
<vvz h="{!kdyz(hlavni>0; vypHlavni; '')}" v="{!kdyz(vedlejsi>0; vypVedlejsi; '')}"/>
<dvz h="{!kdyz(hlavni>0 a vedlejsi>0; minZaHlavni; '')}" v="{!kdyz(hlavni>0 a vedlejsi>0; minZaVedlejsi; '')}"/>
<mvz>{vymer}</mvz>
<uvz>{vymer}</uvz>
<vzza>{nenula(zamVz)}</vzza>
<vzsu>{vymer+zamVz}</vzsu>
<vzsvc>{vlastni}</vzsvc>
<poj>{pojistne}</poj>
<slev>0</slev>
<pojposlev>{pojistne}</pojposlev>
<zal>{zalohySoc+0}</zal>
<ned>{doplatekSoc}</ned>
</pvv>
<prihldp pokud="{vedlejsi>0 a prihlaska}">A</prihldp>
<zal ved="{dalsiCinnost}" pau="{kdyz(pristiPausal; 'A'; '')}" vzpm="{kdyz(dalsiCinnost='H' a zacatek; 'A'; '')}" vz="{dalsiZaklad}" dp="{dalsiZaloha}" np="{kdyz(hlavni>0 nebo vedlejsiUcast; nemocenske; 0)}"/>
<pre vra="{kdyz(doplatekSoc<0 a preplatek='U'; -doplatekSoc; '')}" kam="{kdyz(doplatekSoc<0 a preplatek='U'; 'U'; '')}"><rok pokud="{doplatekSoc<0 a preplatek<>'U'}">A</rok><bs pu="{kdyz(doplatekSoc<0 a preplatek='U'; ucetPred; '')}" cu="{kdyz(doplatekSoc<0 a preplatek='U'; ucetCislo; '')}" kb="{kdyz(doplatekSoc<0 a preplatek='U'; ucetBanka; '')}"/><adr/></pre>
<prizn><pov>A</pov><elektr>A</elektr><por>N</por></prizn>
<spo><name/><adr/></spo>
<dat dre="{dnes}"/>
</prehledosvc>
</OSVC>
"""

    private const val SUBJECT = """<VetaP c_ufo="{fuKraj}" c_pracufo="{fu}" dic="{dic}" typ_ds="F" prijmeni="{zkrat(prijmeni; 36)}" jmeno="{zkrat(jmeno; 30)}" titul="{zkrat(titul; 10)}" ulice="{zkrat(ulice; 38)}" c_pop="{zkrat(cislice(cp); 6)}" c_orient="{zkrat(co; 4)}"
 naz_obce="{zkrat(obec; 48)}" psc="{cislice(psc)}" stat="ČESKÁ REPUBLIKA" c_telef="{zkrat(telefon; 14)}" email="{zkrat(email; 255)}"/>
"""

    private const val DPH = """<?xml version="1.0" encoding="UTF-8"?>
<Pisemnost nazevSW="Accountant">
<DPHDP3 verzePis="03.01">
<VetaD dokument="DP3" k_uladis="DPH" dapdph_forma="B" typ_platce="{kdyz(platce; 'P'; 'I')}" trans="{kdyz(cast1 nebo cast2; 'A'; 'N')}" rok="{rok}" mesic="{mesic}" ctvrt="{ctvrt}" d_poddp="{dnes}" c_okec="{zkrat(cislice(nace); 6)}"/>
$SUBJECT<Veta1 pokud="{cast1}" obrat23="{r1zaklad}" dan23="{r1dan}" obrat5="{r2zaklad}" dan5="{r2dan}" p_zb23="{r3zaklad}" dan_pzb23="{r3dan}" p_zb5="{r4zaklad}" dan_pzb5="{r4dan}"
 p_sl23_e="{r5zaklad}" dan_psl23_e="{r5dan}" p_sl5_e="{r6zaklad}" dan_psl5_e="{r6dan}" dov_zb23="{r7zaklad}" dan_dzb23="{r7dan}" dov_zb5="{r8zaklad}" dan_dzb5="{r8dan}"
 rez_pren23="{r10zaklad}" dan_rpren23="{r10dan}" rez_pren5="{r11zaklad}" dan_rpren5="{r11dan}" p_sl23_z="{r12zaklad}" dan_psl23_z="{r12dan}" p_sl5_z="{r13zaklad}" dan_psl5_z="{r13dan}"/>
<Veta2 pokud="{cast2}" dod_zb="{r20zaklad}" pln_sluzby="{r21zaklad}" pln_vyvoz="{r22zaklad}" pln_rez_pren="{r25zaklad}" pln_ost="{r26zaklad}"/>
<Veta4 pokud="{cast4}" pln23="{r40zaklad}" odp_tuz23_nar="{r40dan}" pln5="{r41zaklad}" odp_tuz5_nar="{r41dan}" nar_zdp23="{r43zaklad}" od_zdp23="{r43dan}" nar_zdp5="{r44zaklad}" od_zdp5="{r44dan}" odp_sum_nar="{odpocet}"/>
<Veta6 dan_zocelk="{danVystup}" odp_zocelk="{odpocet}" dano_no="{kdyz(vysledekDph<0; -vysledekDph; '')}" dano_da="{kdyz(vysledekDph<0; ''; vysledekDph)}"/>
</DPHDP3>
</Pisemnost>
"""

    private fun amounts(list: String = "") = listOf("zakl_dane1" to "zaklad21", "dan1" to "dan21", "zakl_dane2" to "zaklad12", "dan2" to "dan12")
        .joinToString(" ") { (a, v) -> "$a=\"{haleri(nenula(${if (list.isEmpty()) v else "soucet($list; $v)"}))}\"" }

    private val KH = """<?xml version="1.0" encoding="UTF-8"?>
<Pisemnost nazevSW="Accountant">
<DPHKH1 verzePis="03.01">
<VetaD dokument="KH1" k_uladis="DPH" khdph_forma="B" rok="{rok}" mesic="{mesic}" ctvrt="{ctvrt}" d_poddp="{dnes}"/>
$SUBJECT<VetaA1 pro="a1" c_radku="{poradi}" dic_odb="{dic}" c_evid_dd="{zkrat(cislo; 60)}" duzp="{datum}" zakl_dane1="{kdyz(zaklad=0; 0; haleri(zaklad))}" kod_pred_pl="{kod}"/>
<VetaA2 pro="a2" c_radku="{poradi}" k_stat="{stat}" vatid_dod="{zkrat(dic; 12)}" c_evid_dd="{zkrat(cislo; 60)}" dppd="{datum}" ${amounts()}/>
<VetaA4 pro="a4" c_radku="{poradi}" dic_odb="{dic}" c_evid_dd="{zkrat(cislo; 60)}" dppd="{datum}" ${amounts()} kod_rezim_pl="0" zdph_44="N"/>
<VetaA5 pokud="{pocet(a5)>0}" ${amounts("a5")}/>
<VetaB1 pro="b1" c_radku="{poradi}" dic_dod="{dic}" c_evid_dd="{zkrat(cislo; 60)}" duzp="{datum}" ${amounts()} kod_pred_pl="{kod}"/>
<VetaB2 pro="b2" c_radku="{poradi}" dic_dod="{dic}" c_evid_dd="{zkrat(cislo; 60)}" dppd="{datum}" ${amounts()} pomer="{kdyz(podil<100; 'A'; 'N')}" zdph_44="N"/>
<VetaB3 pokud="{pocet(b3)>0}" ${amounts("b3")}/>
<VetaC obrat23="{haleri(nenula(soucet(a4; zaklad21)+soucet(a5; zaklad21)))}" obrat5="{haleri(nenula(soucet(a4; zaklad12)+soucet(a5; zaklad12)))}"
 pln23="{haleri(nenula(soucet(b2; zaklad21)+soucet(b3; zaklad21)))}" pln5="{haleri(nenula(soucet(b2; zaklad12)+soucet(b3; zaklad12)))}" pln_rez_pren="{haleri(nenula(soucet(a1; zaklad)))}"
 rez_pren23="{haleri(nenula(soucet(b1; zaklad21)))}" rez_pren5="{haleri(nenula(soucet(b1; zaklad12)))}" celk_zd_a2="{haleri(nenula(soucet(a2; zaklad21+zaklad12)))}"/>
</DPHKH1>
</Pisemnost>
"""

    val TEMPLATES: Map<String, String> = mapOf("dpf" to DPF, "cssz" to CSSZ, "dph" to DPH, "kh" to KH)

    internal const val TAX_NOTE = "Formulář finanční správy zatím počítá s roky 2024 a 2025. Přiznání za rok 2026 půjde načíst, až ho pro něj otevřou."
}
