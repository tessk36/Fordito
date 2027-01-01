import sys,re,litert_lm
src=open("app/src/main/java/hu/orajegyzet/ai/GemmaEngine.kt",encoding="utf-8").read()
system="".join(re.findall(r'"((?:[^"\\]|\\.)*)"',re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n',src,re.S).group(1)))
def prompt(q,parts,prev=None):
    s="Az alábbi számozott részletekből válaszolj a kérdésre. Csak azt írd, ami a részletekben szerepel; a neveket, számokat és dátumokat pontosan vedd át. A kivételeket és feltételeket is írd le. Legfeljebb 3 rövid mondat, a végén szögletes zárójelben a felhasznált részlet száma, például [2]. Ha a részletekben nincs benne a válasz, csak ennyit írj: NINCS BENNE\n"
    for i,(t,x) in enumerate(parts): s+=f"\n[{i+1}] {t}:\n{x}\n"
    if prev: s+=f"\nElőző kérdés: {prev}\n"
    return s+f"\nKérdés: {q}"
J=[("Megbeszélés, Összefoglaló","Lényeg: A honlap január 29-én indul.\nFeladatok:\n* Takács Dániel: megrendeli a fényképeket – január 12-ig\n* Molnár Péter: megírja a honlap szövegeit – január 20-ig\n* Szalai Nóra: lefoglalja a termet – február 5-ig\n* Takács Dániel: kér egy másik ajánlatot – péntekig\nNyitott kérdések:\n* Ki tartja az előadást?"),
("Megbeszélés, Leirat","Péter, a fényképeket meg tudod rendelni január 12-ig? Meg tudnám, de azon a héten végig Győrben leszek. Dani, megcsinálnád helyettem? Persze, megrendelem én a fényképeket – mondta Takács Dániel. Egy dolog aggaszt: ha a fordító késik, az angol oldal nem készül el az indulásra."),
("Megbeszélés, Leirat","Dani, mi a helyzet a nyomtatóval? Megint elromlott. A javítás 80 ezer forint, egy új 210 ezer lenne. Ezt ma ne döntsük el. A vevőtalálkozót március 18-án tartjuk, legfeljebb 40 vendéggel. És ki tartja az előadást? Azt még nem tudjuk.")]
S=[("Szabályzat, 2. §","2. § (1) A raktár kulcsát a raktáros kezeli. (2) A kulcsot a raktáros távollétében a gondnok veheti át, kivéve hétvégén, amikor csak az igazgató engedélyével adható ki."),
("Szabályzat, 5. §","5. § (1) A leltárt minden év január 31-ig kell elkészíteni. (2) A határidő indokolt esetben egyszer, legfeljebb 15 nappal hosszabbítható meg."),
("Szabályzat, 7. §","7. § A 100 000 forintnál nagyobb értékű eszköz selejtezéséről háromtagú bizottság dönt. Ennél kisebb értéknél a raktáros dönt."),
("Szabályzat, 9. §","9. § A raktárba kísérő nélkül csak dolgozó léphet be. Ez a szabály a tűzoltóságra vészhelyzetben nem vonatkozik.")]
T=[(J,"Mit vállalt Dani?",r"(?s)(?=.*fénykép)(?=.*ajánlat)"),(J,"Miért nem Péter rendeli meg a fényképeket?","Győr"),(J,"Mennyibe kerül egy új nyomtató?","210"),(J,"Ki tartja az előadást?","nem tud|nem dőlt|nem ismert|nincs eld|nyitott|még nem|NINCS"),(J,"Hány vendég jöhet?","40"),(J,"Mikor indul az angol oldal, ha késik a fordító?","nem készül|NINCS"),(J,"Mennyi a fordító díja?","NINCS"),(J,"Mi a honlap címe?","NINCS"),
(S,"Átveheti a gondnok a kulcsot szombaton?",r"igazgató|nem"),(S,"Meddig lehet meghosszabbítani a leltár határidejét?","15"),(S,"Ki dönt egy 60 ezer forintos eszköz selejtezéséről?","raktáros"),(S,"Ki dönt egy 250 ezer forintos eszköz selejtezéséről?","bizottság"),(S,"Bemehet egy vendég egyedül a raktárba?","(?i)nem|csak dolgozó"),(S,"Mennyi a büntetés a kulcs elvesztéséért?","NINCS"),(S,"Hány raktáros dolgozik a cégnél?","NINCS")]

def prompt2(q,parts,prev=None):
    s="Az alábbi számozott részletekből válaszolj a kérdésre. Csak azt írd, ami a részletekben szerepel; a neveket, számokat és dátumokat pontosan vedd át. A kivételeket és feltételeket is írd le. Legfeljebb 4 rövid mondat, a végén szögletes zárójelben a felhasznált részlet száma, például [2]. Ha a kérdezett esetre nincs külön szabály, de a részletek egy hasonló esetet szabályoznak, ezt mondd ki, és írd le a hasonló esetet: „Erre nincs külön szabály. A legközelebbi: …” Ha a részletek nem a kérdés tárgyáról szólnak, csak ennyit írj: NINCS BENNE\n"
    for i,(t,x) in enumerate(parts): s+=f"\n[{i+1}] {t}:\n{x}\n"
    if prev: s+=f"\nElőző kérdés: {prev}\n"
    return s+f"\nKérdés: {q}"
G=[("Gépjármű szabályzat, 3. §","3. § (1) A szolgálati autó tervezett karbantartását a flottakezelő osztályvezetője hagyja jóvá, legalább öt munkanappal előre. (2) A karbantartást hétvégén kell elvégezni, ha az autó egy napnál tovább nem használható."),
("Gépjármű szabályzat, 4. §","4. § (1) Rendkívüli javításnak számít az azonnali beavatkozást igénylő hiba elhárítása. (2) A rendkívüli javítást az igazgatóhelyettes engedélyezi. (3) Ha az igazgatóhelyettes nem érhető el, az ügyeletes vezető engedélyezi, és erről másnap írásban tájékoztatja az igazgatóhelyettest."),
("Gépjármű szabályzat, 6. §","6. § Gumicsere munkaidőben is végezhető, ha az autó két órán belül újra használható. A gumicserét a flottakezelő közvetlenül rendeli meg, külön jóváhagyás nem kell."),
("Gépjármű szabályzat, 8. §","8. § A magáncélú használatért kilométerenként 120 forintot kell fizetni.")]
T+=[(G,"Munkaidőben soron kívüli szerviz jóváhagyását ki végzi? Az autó leállításával nem jár.",r"igazgatóhelyettes|flottakezelő"),(G,"Ki engedélyezi a szélvédő sürgős cseréjét?","igazgatóhelyettes"),(G,"Ki hagyja jóvá az autó festését?","flottakezelő|nincs külön|NINCS"),(G,"Mennyi a szolgálati telefon havi kerete?","NINCS"),(G,"Ki dönt a parkolóhelyekről?","NINCS"),(G,"Kell engedély gumicseréhez?","nem kell|Nem")]
with litert_lm.Engine(sys.argv[1],backend=litert_lm.Backend.CPU(),max_num_tokens=4096,enable_ynnpack=False) as e:
    for name,P in (("regi",prompt),("uj",prompt2)):
        good=0
        for parts,q,ok in T:
            with e.create_conversation(system_message=system,max_output_tokens=400,sampler_config=litert_lm.SamplerConfig(seed=3,top_k=10,top_p=0.9,temperature=0.1)) as k:
                r=k.send_message(P(q,parts)); a=r["content"][0]["text"].strip().replace("\n"," ")
            g=bool(re.search(ok,a)); good+=g
            print("V",name,"OK " if g else "BAD",q,"->",a,flush=True)
        print("V",name,good,"/",len(T),flush=True)
