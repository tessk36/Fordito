# Változási Napló (Changelog) – AssiSten-s (korábban Fülelő Hangjegyzet)

## 1.6.1 teszt (versionCode 50) – Beállítások javítása

- A Beállítások a mentett értékekkel nyílik meg. Eddig üres alapértékekkel indult, ezért a Gemini-kulcs eltűntnek látszott, és a Mentés felülírhatta a kulcsot, a módot és a többi beállítást.
- Minden változás magától mentődik. A Beillesztés azonnal ki is próbálja a kulcsot, és kiírja az eredményt.
- Érthetőbb hibaüzenet, ha a Google visszautasítja a kulcsot.

## 1.6.0 teszt (versionCode 49) – Anonimizálás tárolt táblával

- Három fokozat: nyilvános (jogszabály), belső (szabályozó és minden más irat), szigorúan belső (IBSZ). Az app betöltéskor besorolja az iratot, az adatlapon módosítható.
- Belső irat csak anonimizálva és a tábla jóváhagyása után mehet a Geminihez. A tábla iratonként egyszer készül el: szervezetek, bevezetett rövidítések, iratszámok, nevek.
- Közös, titkosított névjegyzék a telefonon; a kiküldött jelek számozása kérésenként új.
- A hangfelvétel és a diktálás hangja soha nem megy ki; az Online és a Vegyes mód helyett egy „Gemini, anonimizálva” mód van.

## 1.5.10 teszt (versionCode 48) – Hosszú kérdések

- Hosszú, több feltételt felsoroló kérdésnél is talál részleteket a kereső; eddig ilyenkor tévesen azt írta, hogy nem talált semmit.
- Ha a kérdezett esetre nincs külön szabály, ezt kimondja, és a legközelebbi szabályozott esetet írja le.
- A Gemini több részletből dolgozhat (16), a Gemma továbbra is az első néhányból.

## 1.5.9 teszt (versionCode 47) – Nevek elrejtése a Gemini elől

- Nevek, e-mail-címek, telefonszámok és azonosítók helyett jelek mennek a Geminihez (SZEMÉLY1, TELEFON1); a válaszba a telefon írja vissza az eredetit, a mondathoz illő raggal. Alapból be van kapcsolva, saját listával bővíthető.
- Bekapcsolva a hang Online módban sem megy fel, a leirat a telefonon készül.
- „Mi ment ki legutóbb?”: a Gemininek küldött utolsó 10 szöveg megnézhető és törölhető.
- A névlista a Faker és a faker-js magyar listáiból (MIT) és saját kiegészítésből áll.

## 1.5.8 teszt (versionCode 46) – Egy beállítás, minden funkció

- A Beállításokban választott mód a Kérdezzre, a diktálásra és az adatlapokra is érvényes. Minden válasznál látszik, melyik motor készítette; ha a Gemini nem elérhető, a telefon válaszol, és ezt az app jelzi.
- Belső irat: betöltéskor vagy az adatlapon jelölhető; a szövege Gemini módban is a telefonon marad.
- A „Mindent” kérdésre áttekintést ad. A Gemini-beállítások gombjai nem törnek szét.

## 1.5.7 teszt (versionCode 45) – Saját diktálás

- Mikrofongomb a Kérdezzben: a kérdést a telefonon futó Whisper írja le magyarul, a billentyűzet diktálása nélkül. A hang nem kerül lemezre tartósan, legfeljebb 28 másodperc.

## 1.5.6 teszt (versionCode 44)

- A kérdésmező magyar nyelvet kér a billentyűzettől, hogy a diktálás ne más nyelven figyeljen.

## 1.5.5 teszt (versionCode 43) – Zárolás

- Megnyitáskor és egy perc távollét után ujjlenyomat vagy a telefon képernyőzára kell. Alapból be van kapcsolva; a kikapcsolásához is azonosítás kell.
- Az alkalmazásváltóban nem látszik a tartalom. A felvétel és a feldolgozás zárolva is fut.

## 1.5.4 teszt (versionCode 42) – Diktálás a Kérdezzben

- A kérdésmező az Android saját szövegmezője, hogy a diktálás ne írja be többször ugyanazt; a megismételt kérdést az app küldéskor is egyre vonja össze.
- Várakozás közben is látszik a kérdés és a beviteli mező.

## 1.5.3 teszt (versionCode 41) – Nagy tudásbázis

- **Kereső:** magyar szótári szótő (Hunspell), elváló igekötő („vehetem át” → átvétel), „meddig” → határidő; az index a lemezen van (SQLite FTS4), ezért sok tankönyv és szabályzat mellett is használható.
- **Betöltés:** egész mappa (az almappa neve lesz a téma), HTML és ZIP (pl. Confluence HTML-export), leállítható.
- **Beolvasás:** PDF-nél oldalszám a hivatkozásban, ismétlődő fejléc és oldalszám nélkül, feloldott elválasztással; Word-táblázat soronként egyben.
- Új típusok: kézikönyv, segédlet, tankönyv. Az eredeti fájl az adatlapról megnyitható. Tömeges adatlap-kitöltés és jóváhagyás.

## 1.5.2 teszt (versionCode 40) – Dokumentumtár

- **Dokumentumtár** témák szerint, szűréssel; egyszerre több fájl is betölthető. A Gemma kitölti az adatlapot (cím, típus, szám, dátum, tartalom, téma), a felhasználó hagyja jóvá; a szám és a dátum csak akkor marad meg, ha a szövegben is szerepel.
- Egy dokumentum több témához és projekthez is köthető. Azonos tartalom nem kerül be kétszer, új változatnál a régi archívumba megy.
- **Kérdezz:** „Miben keressek?” választó (minden, projekt, téma, dokumentum, jegyzet) a gombsor helyett; a kérdésben megnevezett dokumentumot az app magától kiválasztja.
- **Adatvédelem:** a jegyzetek, hangfájlok és dokumentumok kimaradnak az Android Google-mentéséből. Telefonok közti közvetlen átköltöztetésnél átkerülnek.
- Adatbázis 7-es változat; az 1.5.0–1.5.1-ben betöltött dokumentumok átkerülnek.

## 1.5.1 teszt (versionCode 39) – Áttekintő kérdések

- „Mi van benne?”, „Miről szól?”, „Foglald össze!”: az app a teljes dokumentumból vett mintából áttekintést ír, nem a kulcsszavas keresőt használja.

## 1.5.0 teszt (versionCode 38) – Kérdezz modul

- Új képernyő: kérdés a jegyzetekről és a betöltött dokumentumokról (PDF, DOCX, TXT, MD), egy dokumentumra vagy jegyzetre szűkítve is.
- A válasz mindig a telefonon futó Gemmától jön, mellette szó szerint az eredeti részlet. Ha nincs találat, az app ezt írja ki.
- Jogszabály §-onként, más szöveg címsoronként darabolva; magyar kulcsszavas (BM25) kereső.

## 1.4.8 teszt (versionCode 37) – Dupla feladat, jegyzőkönyv nyelvezete

- Az „ajánlat” és az „árajánlat” ugyanaz a vállalás, ha az ember és a határidő is egyezik: nem kerül be kétszer.
- **Jegyzőkönyv, Részletes jegyzet:** a jövőbeli esemény nem múlt idejű, a kockázat feltételes marad.
- „vendégkel” → „vendéggel” (a leirat alapján), „18-án tartogatott” → „18-án lesz”.

## 1.4.7 teszt (versionCode 36) – Egy ellenőrzött lista minden gombhoz

- **Teendők, Vezetői, Jegyzőkönyv:** a feladat, a döntés és a nyitott kérdés az ellenőrzött összefoglalóból jön, így nem térnek el egymástól. A Teendők és a Vezetői azonnal kész.
- **Ki vállalta:** a „Jó, kérek egy ajánlatot” mondathoz a megszólításból („Dani, mi a helyzet?”) kerül a név.
- A kimaradt vállalást az app pótolja a feladatok közé; a nyitott kérdések pontosabb utasítást kaptak.
- Értelmetlen nyitott kérdés és „nem döntöttek” típusú döntés kimarad; a feladat harmadik személyben áll; „kitartja az előadást. Azt még nem tudjuk” → „ki tartja”.

## 1.4.6 teszt (versionCode 35) – Szokatlan szavak

- **Létező, de oda nem illő szavak:** az app a megbeszélések szókincséből (kb. 770 szótő, 12 szakterület) keres hasonló szót, és a Gemma a mondat alapján választ („erőkészületekről” → „előkészületekről”). Az eredeti szó megmarad, a javaslat zárójelben áll mögötte.

## 1.4.5 teszt (versionCode 34) – Nyitómondat

- A félrehallott nyitószó („Kézni a heti megbeszélést”) már a leiratban „Kezdjük” lesz, de csak mondat elején, megbeszélés, értekezlet, egyeztetés, tárgyalás vagy ülés előtt.

## 1.4.4 teszt (versionCode 33) – Elveszett API-kulcs, átadott feladat, Gemini-összefoglaló

- **Beállítások:** a „Frissítés” (modell-lista) és a modellimport már nem törli a még el nem mentett kulcsot és módot. A kulcs csillagozva látszik.
- **Hibaüzenet:** ha az új összefoglaló nem készül el, a valódi ok látszik, nem egy korábbi figyelmeztetés. Átmeneti Gemini-hibánál az app egyszer újrapróbálja.
- **Kimondott átadás** („ezt átveszi tőle Fekete Ádám”) modell nélkül, szabályból kerül az új felelőshöz.
- **Teendők gomb Gemmával:** az ellenőrzött feladatlistából készül a táblázat, így az átadott feladat egyszer, az új felelőssel szerepel, és felelős nélküli, értelmetlen sor nem kerül bele.
- Átadott feladatnál látszik, ki helyett vette át az új felelős („Barta László helyett”).
- **Jegyzőkönyv és a többi típus:** a félrehallott szavak javítása itt is lefut.
- **Leirat javítása feldolgozás közben:** a kész összefoglaló már nem írja vissza a régi leiratot.
- **A Gemini is a kötött szerkezetet adja:** név szerinti feladatok, döntések, kockázatok, nyitott kérdések.
- Feldolgozás közben egy állapotjelző van, és látszik, hogy az összefoglaló még az előző. Az ellenőrzés naplója másolható (Haladó).

## 1.4.3 teszt (versionCode 32) – Megnyitható feldolgozás közben

- A készülő jegyzet a kezdőlapról és az előzményekből is megnyitható; a leirat már olvasható, a szerkesztés a befejezésig zárolva van.
- A Beállítások alján látszik a verziószám.

## 1.4.2 teszt (versionCode 31) – Átadott feladat

- Az átadást („ezt átveszi tőle…”) az app a leiratban keresi meg, és a feladatot az új felelőshöz írja akkor is, ha az összefoglalóban csak a régi szerepelt.
- Az ugyanarról szóló nyitott kérdésből a pontosabb marad.
- Leállítás után a leirat állapotsora a felvétel közbeni átírás sebességét is mutatja.

## 1.4.1 teszt (versionCode 30) – Ellenőrzött feladatok és nyitott kérdések

- Ha ugyanaz a feladat két embernél szerepel, a Gemma külön kérdésre eldönti, kié végül (átadott munka).
- A leiratban kimondottan nyitva hagyott dolgokból a Gemma egyenként kérdést ír, és a hiányzók bekerülnek a nyitott kérdések közé.

## 1.4.0 teszt (versionCode 29) – Átírás már felvétel közben

- A Whisper beszédszünetnél vágott, legfeljebb 27 mp-es darabokban már felvétel közben dolgozik; leállítás után csak az utolsó darab és a hátralék marad. A szöveg, az elmaradás és a sebesség a kezdőlapon látszik.
- A hang elsőbbséget élvez: a nyers felvétel folyamatosan mentődik, az átírás hibája nem érinti. Ha az app felvétel közben leáll, a következő indításkor a jegyzet feldolgozódik.
- Melegedésnél, 15% alatti töltésnél és más jegyzet összefoglalása közben az átírás szünetel.
- Kikapcsolható (Beállítások → „Leirat már felvétel közben”); Online módban nem fut.
- Téma nélküli felvétel legfeljebb 3 óra (eddig 45 perc), 10 perccel előtte figyelmeztetéssel.
- Az átírás időkorlátja a felvétel hosszához igazodik; a fix 30 perc a hosszú felvételt megszakította.

## 1.3.9 teszt (versionCode 28) – Javaslat a leiratban, feltételes kockázat

- A leirat gyanús szavai mögé a Gemma zárójelben odaírja a javaslatát: „Vöröseszter (Vörös Eszter?)”. Az eredeti szó marad. Csak betűre hasonló, létező szó kerülhet be; az összefoglaló már a javasolt alakból készül.
- A kockázat feltételes marad („ha a fűtés nem készül el…”).
- Alacsonyabb hőmérséklet (0,3 → 0,1) és top-K (40 → 10), mérés alapján.

## 1.3.8 teszt (versionCode 27)

- Kisebb APK: kimaradnak az emulátorhoz és a 32 bites telefonokhoz való motorfájlok.

## 1.3.7 teszt (versionCode 26)

- A „lejára” (régies alak) is gyanúsnak számít.

## 1.3.6 teszt (versionCode 25)

- Az újraírt sor megtartja a felsorolásjelet és a címet; a saját szótár szavait a Gemma nem írja át.

## 1.3.5 teszt (versionCode 24) – Nem létező szavak kiemelése

- Offline magyar helyesírás-ellenőrző (Hunspell 1.7.2 és a Magyar Ispell 1.9 szótár, MPL/LGPL).
- A Gemma a saját, nem létező szavait tartalmazó sort egyszer újraírja; a nevek és a számok nem változhatnak.
- Ami így is marad, az összefoglalóban és a leiratban borostyán háttérrel, dőlten, aláhúzva látszik. A jegyzet tetején a szavak listája: koppintásra javítható, vagy megjegyezhető a saját szótárba.

## 1.3.4 teszt (versionCode 23) – Finomított Gemma-utasítás, hosszabb szöveg egyben

- Új összefoglaló-utasítás, valódi E4B-vel mérve: a megváltozott határidőből és felelősből a végleges kerül be, a nyitott kérdés megnevezi a tárgyát, a kockázat nem ismétli a döntést.
- A decemberi Gemma-fájlokkal kétszer akkora keret: a hosszabb megbeszélés is egyben, darabolás nélkül fér be.
- Gemma-összefoglalónál a „Jegyzet” és a „Kulcsfogalmak” rész nem jelenik meg.

## 1.3.3 teszt (versionCode 22) – Sérült modellfájl felismerése

- Importáláskor és sikertelen modelltesztnél az app összeveti a Gemma-fájlt a Google eredetijének SHA-256 ujjlenyomatával, és kimondja, ha sérült.
- Importáláskor százalékos haladás; a letöltések között az új (decemberi) E4B is szerepel.

## 1.3.2 teszt (versionCode 21) – Valódi modellel kimért összefoglaló

- Az összefoglaló utasítása mintapéldát kapott: a próbákon az E2B és az új E4B is minden ember feladatát felsorolta.
- „…-ról nem töltöttünk” az összefoglalónak már „nem döntöttünk”; az üres („nincs megadva”) részek eltűnnek.

## 1.3.1 teszt (versionCode 20) – Rendezettebb összefoglaló, négyféle Gemma-próba

- **Összefoglaló:** szigorúbb utasítás (a Lényeg megnevezi a témákat, minden vállalás a Feladatokhoz kerül), és utólagos rendezés: a „Név …” kezdetű döntés átkerül a feladatokhoz, a kettőzött és az üres részek eltűnnek.
- **Leirat:** a „Téma:” címke nem szivárog át a Whisper súgószövegéből.
- **Gemma-próba:** gyors GPU → pontosabb GPU → új GPU-eljárás → processzor; az első értelmesen válaszoló mód marad meg. Amelyik kilépteti az appot, azt legközelebb kihagyja.
- **Beállítások:** a ritkán kellő számértékek eltűntek (a mentett értékek élnek tovább), a letöltési linkek és az adattörlés nincs szem előtt.

## 1.3.0 teszt (versionCode 19) – Három mód, tiszta leirat, kötött összefoglaló

- **Három mód** az „Alap elemző” és az „Adatvédelmi zár” helyett: Offline, Vegyes (csak a szöveg megy a Gemininek), Online. Csendes átváltás nincs: hálózat nélkül a felvétel vagy az összefoglaló vár, és kérésre helyben készül el.
- Egyszerűbb beállítások: állapotsor a hiányzó modellekkel/kulccsal, „Összefoglaló is készüljön” kapcsoló, a ritkán kellő részek a Haladó alatt.
- **Leirat:** a darabhatár beszédszünetbe kerül; ha nincs szünet, az illesztés a félbevágott és félrehallott szavakat is elhagyja. A búcsúmondat miatt többé nem vész el egész darab.
- **Összefoglaló:** alapból kötött szerkezet (lényeg, döntések, feladatok, kockázatok, nyitott kérdések).
- **Háttérben is elkészül** a Jegyzőkönyv, Teendők stb., ha közben elhagyod a képernyőt.
- **Gemma-próba:** csak értelmes magyar válasz számít sikernek; ha a gyors GPU-számolás halandzsát ad, pontosabb (32 bites) számolással is megpróbálja. Modellenként külön gyorsítótár.
- Jól látszik, ha az összefoglaló nem AI-val készült.

## 1.2.2 teszt (versionCode 18) – Biztonságosabb Gemma-csere

- Ha a GPU nem indul el, az app kiírja az okát (importnál, tesztnél és időtúllépésnél is).
- A régi Gemma csak akkor törlődik, ha az új már válaszolt a próbán.
- Időtúllépés miatt a modell nem törlődik, ha nincs másik telepítve; a próba ideje 120 helyett 240 mp.
- A Gemma letöltő linkjei az AI Edge Gallery aktuális változatára mutatnak.

## 1.2.1 teszt (versionCode 17) – Az új Gemma 4 fájlok betöltése

- **Hibajavítás:** LiteRT-LM 0.11.0 → 0.21.0. A Hugging Face-en decemberben kicserélt Gemma 4 fájlokat a régi motor „Weights section offset is only supported for GPU backend” hibával elutasította.
- A Gemma letöltő linkjei rögzített modellváltozatra mutatnak.
- Betöltési hibánál a GPU és a CPU hibája is látszik.

## 1.2.0 teszt (versionCode 16) – Rövid leirat is a Gemmához kerül, gyorsabb Whisper

- Külön tesztapp (`hu.orajegyzet.teszt`, „AssiSten-s 1.2 teszt”): a régi mellé települ, a modelleket ebbe is importálni kell.
- **Hibajavítás:** 400 karakter vagy 4 mondat alatt a Gemma jelzés nélkül kimaradt. Mostantól 120 karaktertől fut, alatta pedig a jegyzet kiírja az okot.
- **Hibajavítás:** a tokenbecslés 4 helyett 2,5 karakter/token, így a hosszú magyar leirat nem fut ki a 4000 tokenes keretből (több, kisebb blokk készül).
- **Whisper:** ARM gyorsító utasításokkal fordul (dotprod, fp16, i8mm); Snapdragon 8 Gen 1 vagy újabb kell hozzá.
- Új letöltési link: magyarra finomhangolt Whisper large-v3-turbo.
- GitHub Actions: minden feltöltéskor lefutnak a tesztek, és elkészül az APK.

## 1.1.8 (versionCode 15) – Összeomlás javítása döntés / feladat törlésekor

- **Hibajavítás:** a Projekt Asszisztensben egy döntés/kockázat vagy egy Gantt-feladat **törlése** összeomlást okozott (NullPointerException). A szerkesztett elem a törlés indításakor már ki volt ürítve, mire a háttérmenet futott. A törlendő elem most előre rögzítődik.

## 1.1.7 (versionCode 14) – Összecsukható Iskolai mód

- A Beállításokban az Iskolai mód is összecsukható szakasz lett (alapból csukva), mint a többi; a fejléc mutatja az állapotát („Iskolai mód: be/ki”).

## 1.1.6 (versionCode 13) – Gemini-modellek lekérése a kulcsoddal

- **Hiba volt:** a Gemini-modellválasztó egy beégetett, 5 elemű listát mutatott, amelyből a `gemini-3.5-flash` és a `gemini-3.7-flash` 2026. október 8-án kivezetésre került.
- Új **„🔄 Frissítés”** gomb (Beállítások → Online (Gemini)): az app a saját API-kulcsoddal lekéri az összes elérhető modellt (ListModels), és a jegyzetkészítésre alkalmasakat mutatja (a TTS, kép, élő, beágyazó stb. modellek kiszűrve). A lista megmarad a következő indításra.
- A választó rádiógombos lista lett, rövid megjegyzéssel (gyors/olcsó, kiegyensúlyozott, legerősebb); a jelenleg kiválasztott modell akkor is látszik, ha már nincs a listán.
- Frissített beépített tartaléklista (`GeminiModels.FALLBACK`): 3.1-flash-lite, 3.5-flash-lite, 3.6-flash, 3.8-flash, flash-latest, 3.1-pro-preview. Ezt használja a 404-es tartalékváltás is.

## 1.1.5 (versionCode 12) – Mentett AI-jelentések és havi összefoglaló

- **Hiba volt:** a projektjelentések (Vezetői, Státusz, QA) és a jegyzetek típusos összefoglalói (Vezetői, Jegyzőkönyv, Teendők, Részletes) csak a képernyőn látszottak, bezáráskor elvesztek.
- Új `ai_reports` tábla (adatbázis 5 → 6, adatvesztés nélküli migráció). Mentődik:
  - minden elkészült projektjelentés (a Gemini-újrafogalmazás is, külön tételként);
  - a jegyzetek AI-val (Gemini / Gemma) készült típusos összefoglalói – a jegyzethez és a projekthez is.
- **Projekt Asszisztens → „Jelentések” fül:** a mentett jelentések időrendben, motorral; koppintásra megnyílik, törölhető.
- **Jegyzet nézet → „Mentett összefoglalók”:** lenyitható lista, másolás, törlés.
- **„📅 Havi összefoglaló”** gomb (az utolsó 6 hónapból választható): a hónap megbeszéléseiből (összefoglalóval), a hónapban mentett jelentésekből, döntéseiből, kockázataiból és feladataiból készül, majd a Jelentések fülre mentődik. Gemini → Gemma → offline vázlat útvonalon; Gemmán a 4000 tokenes kerethez arányosan rövidített tényblokkal.
- A projekt törlésekor a hozzá tartozó mentett jelentések is törlődnek.

## 1.1.4 (versionCode 11) – Pontosabb Whisper-leirat, modell-áttekintés, letöltési linkek

- **Szótár a Whispernek** (Beállítások → Feldolgozás → Leirat): nevek, szakszavak vesszővel; a felvétel témája automatikusan hozzáadódik. A Whisper ezek írásmódját követi (initial prompt).
- **Pontosabb átírás** kapcsoló: beam search (5 változat) a gyors, mohó dekódolás helyett; kb. 1,5–2× lassabb. Bekapcsolva a leirat időkorlátja 30 helyett 60 perc.
- A whisper.cpp JNI-hívása megkapja a szótárt és a beam-méretet (`WhisperDecodeConfig`).
- **Betöltött modellek** kártya (Beállítások → Modellek):
  - Whisper: a fájl fejlécéből felismert típus (pl. „large-v3-turbo · q5_0”), méret, eredeti fájlnév; figyelmeztet, ha csak angol (.en) modell van fent;
  - Gemma: változat (E2B / E4B), méret, eredeti fájlnév.
- A Whisper-import ellenőrzi, hogy valódi ggml-modellt választottál-e, és megjegyzi az eredeti nevet.
- **Közvetlen letöltési gombok**: Whisper large-v3-turbo q5_0 / q8_0, Gemma 4 E2B / E4B.

## 1.1.3 (versionCode 10) – Egyszerűbb Feldolgozás-beállítások

- **A „Mód” sor (Offline / Online / Automatikus) megszűnt.** A működés mindig automatikus, a motort az **Alap elemző** dönti el:
  - Gemma 4 (helyben): minden a telefonon készül (Whisper + Gemma 4); a Gemini csak kérésre;
  - Gemini (felhő): a Gemini ír át és elemez; hálózat nélkül automatikusan helyben készül.
- **A „Gemma 4 használata” kapcsoló megszűnt:** ha telepítve van, a Gemma mindig rendelkezésre áll.
- A „csak Wi-Fi-n” kapcsoló csak Gemini alap elemzőnél látszik.
- Megmaradt: **Adatvédelmi zár** (kérésre sem fut Gemini).
- Egyszeri átállás frissítéskor: Offline mód → Gemma 4 alap elemző; Online mód → Gemini alap elemző.
- A színtéma az alap elemzőt követi: Gemma 4 vagy zár = borostyán, Gemini = zöld.
- Új tiszta döntési logika (`EngineRouting`) tesztekkel; a „Jelenleg:” sor is ebből készül.

## 1.1.2 (versionCode 9) – Enyhébb, de név- és számérzékeny ellenőrzés

- **Hibajavítás:** a Gemma-összefoglaló gyakran elveszett a „hallucináció-szűrő” miatt. A régi szűrő a szavak 60%-os egyezését várta a leirattal, ami átfogalmazó összefoglalónál (és Whisper-elírásoknál) túl szigorú.
- Új egyezésvizsgálat (`Coherence`):
  - 20% alatt: a válasz elvetve, kivonat készül (a figyelmeztetés megmutatja a pontos egyezést);
  - 20–35% között: a Gemma szövege **megmarad**, sárga figyelmeztetéssel és az egyezés százalékával;
  - külön jelzés, ha az összefoglalóban **a leiratban nem szereplő név vagy szám** van (a lista- és táblázatsorszámok nem számítanak).
- A figyelmeztető kártyán új **„Kivonat”** gomb: egy érintéssel látható a nem AI-s kivonat is.
- A projektjelentések Gemma-ága ugyanezt a logikát használja.

## 1.1.1 (versionCode 8) – Valóban eltérő összefoglaló-típusok, átlátható Gemma-beállítás

- **Hibajavítás – egyforma összefoglalók:** a „Vezetői / Jegyzőkönyv / Teendők / Részletes jegyzet” gombok eddig ugyanazt a JSON-alapú, 8–12 mondatos jegyzetet kérték (Geminin), illetve ugyanazt a „foglald össze N mondatban” utasítást (Gemmán). Mostantól minden típus saját szerkezetet ír elő (`SummaryStyles`):
  - Vezetői: ≤150 szó, Lényeg / Döntések / Kockázatok / Következő lépés;
  - Jegyzőkönyv: Tárgy, Résztvevők, Napirendi pontok, Elhangzottak, Határozatok, Felelősök és határidők;
  - Teendők: táblázat (Feladat | Felelős | Határidő);
  - Részletes jegyzet: témakörönkénti alcímek + Kulcsfogalmak.
- Gemini: új `generateFreeText` hívás kötött JSON-séma nélkül, így a kért szerkezet megmarad (a projektjelentések is ezt használják).
- Gemma: hosszú leiratnál a blokkokból előbb tények gyűjtése, majd a kért stílusban egyetlen végső összefoglaló; a szerkezet szavai (pl. „Határozatok”) nem számítanak hallucinációnak.
- **Beállítások → Feldolgozás:** új „Jelenleg: …” sor mutatja, ténylegesen melyik motor készíti az összefoglalót (és miért). A Gemma-kapcsoló felirata egyértelműbb.
- A Gemma ismétlés-szűrője megőrzi a sortöréseket, így a címsoros, felsorolásos és táblázatos válasz nem esik szét egyetlen bekezdéssé (projektjelentéseknél is).
- Stílusos Gemma-összefoglalónál nagyobb hely marad a válasznak (500 helyett 1200 token), hogy a jegyzőkönyv és a részletes jegyzet ne szakadjon el.
- A jegyzetmegjelenítő táblázatot is rajzol (a „Teendők” típus táblázata nem nyers `|` jelekkel látszik).
- Ha a „Gemma 4 használata” ki van kapcsolva, a telepített modell már nem kényszeríti offline kivonatra a feldolgozást – a Gemini fut.

## 1.1.0 (versionCode 7) – Gemma 4 a LiteRT-LM motoron

- **Motorcsere:** a MediaPipe (`tasks-genai`) helyett a LiteRT-LM (`litertlm-android:0.11.0`, ugyanaz, mint a Google AI Edge Gallery 1.0.20-ban). Így fut a **Gemma 4 E2B** (`gemma-4-E2B-it.litertlm`, 2,59 GB).
- Gyorsító: először GPU, hiba esetén automatikusan CPU; a ténylegesen használt gyorsító látszik az import és a modellteszt eredményében.
- Tokenkeret 2048 → 4000 (a Gallery Gemma 4-beállítása), így ritkábban kell blokkosítani.
- A modell rögzített neve: `files/models/gemma.litertlm`. Indításkor a régi néven (pl. `gemma.task`) mentett, de valójában `.litertlm` tartalmú fájl **automatikusan átneveződik** – a korábban betöltött Gemma 4 újraimportálás nélkül működik.
- Az import csak `.litertlm` fájlt fogad (fejléc: `LITERTLM`), ellenőrzi a szabad helyet és a teljes átmásolást; a régi `.task` fájlra érthető üzenetet ad.
- **Alap elemző választó** (Beállítások → Feldolgozás): Gemma 4 (helyben, alapértelmezett) / Gemini (felhő). Gemma-alapnál a Gemini csak akkor fut, ha nincs telepített Gemma-modell, vagy kérésre („Újrafogalmazás Geminivel”).
- `minSdk` 26 → 31 (Android 12+), a LiteRT-LM igénye.

## 1.0.4 (versionCode 6) – AssiSten-s

**Átnevezés**
- Az app neve **AssiSten-s** (indítóikon, nyitóképernyő, widget, e-mail-tárgy, APK-név).
  A belső azonosító (`hu.orajegyzet`) és az adatbázis változatlan: a frissítés megtartja az adatokat.

**P1 – Gemma-import javítása**
- A modell mindig rögzített néven kerül a `files/models` mappába (`gemma.task` / `gemma.bin`);
  az eredeti fájlnév csak a beállításokba kerül. Közös modellkeresés: `GemmaModel.file()`.
- Indításkor az 1.0.3 által eredeti néven mentett Gemma automatikusan átnevezésre kerül.
- Az import hibái láthatók (piros szöveg + Snackbar); a `.litertlm` (Gemma 4) érthető üzenettel elutasítva.
- Import után próbabetöltés (120 mp időkorlát); sikertelen betöltésnél a fájl törlődik.
- A modellnév mentése már nem írja felül a titkos mezőket (külön `setGemmaModelName`).

**P2 – Valódi folyamatlépések és forrásjelvény**
- A tréfás, körbeforgó feliratok helyett a valódi lépés látszik (pl. „Leirat: 3/12 darab (Whisper)",
  „Összefoglaló: Gemma (2/4 blokk)"). Új oszlop: `notes.progress` (Room-migráció 4 → 5).
- Minden jegyzeten jelvény: „📱 Gemma" / „☁ Gemini" / „Kivonat (nem AI)" / „Offline vázlat";
  figyelmeztetésnél sárga sáv „Összefoglaló újra" gombbal (`summaryEngine`, `summaryWarning`).

**P3 – Projektjelentések offline is**
- Vezetői összefoglaló, Státuszjelentés és QA-audit kódban összeállított tényblokkból (`ReportBuilder`).
- Útválasztás: adatvédelmi zár → Gemma; Gemini csak engedélyezett módban ÉS tényleges hálózattal,
  hibánál Gemma; modell nélkül „Offline vázlat" sablon. A prompt soha nem kerül a kivonatolóba.
- „Újrafogalmazás Geminivel" gomb, ha a jelentés offline készült és most van hálózat.

**P4 – Stílusos összefoglaló hosszú leiratnál**
- A 2048 tokenes keretbe nem férő szöveget blokkonként foglalja össze (map-reduce), a Gemma
  egyszer töltődik be, blokkonként 120 mp, összesen 10 perc időkorláttal; a meleg Whisper előtte elenged.
- A stílusgombok is ellenőrzik a hálózatot, és Gemini-hibánál Gemmára esnek vissza.

**P5 – Vosk eltávolítása**
- Kikerült a `vosk-android` és a JNA függőség, a Vosk-import és -ág; a régi Vosk-modell indításkor törlődik.

**P6 – Iskolai mód kapcsoló**
- Beállítások → „Iskolai mód (órarend, csengetés, widget)". Kikapcsolva az órarend rejtve,
  a csengetések törölve, a widget letiltva; az adatok megmaradnak. Frissítéskor bekapcsolt, ha van felvitt óra.

## [1.0.2] - 2026-03-24
### Hozzáadva & Fejlesztve
- **Szoftveres biztonság és titkosítás**: Android KeyStore AES/GCM/NoPadding titkosítás bevezetése a Gemini API-kulcsokhoz és az SMTP-jelszavakhoz (`SecretCipher`).
- **Adatbázis migráció és sémaexport**: Room sémaexport engedélyezése (`3.json`) és `.fallbackToDestructiveMigration()` eltávolítása az adatvesztés megelőzésére.
- **Hálózati biztonság**: API-kulcs eltávolítása az URL-ekből, küldése biztonságos `x-goog-api-key` fejlécben.
- **ANR és szálkezelés javítása**: A felvételindítás nem blokkolja a fő szálat; azonnali előtér-szolgáltatási értesítés induláskor (`RecordingService`).
- **16 KB-os lapméret-igazítás (Android 15+)**: C++ CMake linkbeállítások frissítése (`-Wl,-z,max-page-size=16384`) a natív Whisper library-khez.
- **Felületi szerkesztés**: Döntések, kockázatok és Gantt WBS feladatok szerkesztési lehetősége ✏️ ikonokkal. Összecsukható projekt kártyák a tisztább felületért.
- **Hibakezelés**: Korrigált HTTP 400/401/403/429 hibakezelés és méretellenőrzés a felesleges fájlfeltöltések elkerülésére.
