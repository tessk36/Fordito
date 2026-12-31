import sys,re,litert_lm
B="app/src/main/java/hu/orajegyzet/ai/"
st=open(B+"SummaryStyles.kt",encoding="utf-8").read()
P=re.search(r'const val DEFAULT = """(.*?)"""',st,re.S).group(1).replace("$EXAMPLE",re.search(r'val EXAMPLE = """(.*?)"""',st,re.S).group(1))
system="".join(re.findall(r'"((?:[^"\\]|\\.)*)"',re.search(r'const val SYSTEM_INSTRUCTION =(.*?)\n\n',open(B+"GemmaEngine.kt",encoding="utf-8").read(),re.S).group(1)))
RAW="Sziasztok, kezdjük a megbeszélést. Itt van Molnár Péter és Takács Dániel, én pedig Szalai Nóra vagyok. Három dologról beszélünk: az új honlapról, az irodai nyomtatóról és a márciusi vevőtalálkozóról. Péter, hogy áll a honlap? Majdnem kész, de a fényképek még hiányoznak. Eredetileg január 15-én indultunk volna, de ez így nem fog menni. Akkor mikor legyen? Szerintem január 29-e reális. Rendben, akkor január 29-én indul a honlap. Péter, a fényképeket meg tudod rendelni január 12-éig? Megtudnám, de azon a héten végig Győrben leszek. Dani megcsinálnád helyettem? Persze, megrendelem én a fényképeket@D. Január 12-éig meglesz. Köszönöm, Dani! Péter, neked akkor a szövegek maradnak. Igen, a honlap szövegeit január 20-án megírom@P. Egy dolog aggaszt: ha a fordító késik, az angol oldal nem készül el az indulásra, Jó, ezt figyeljük. Jöjjön a nyomtató. Dani, mi a helyzet? Megint elromlott? A javítás 80 ezer forint egy új 210 ezer lenne. Ezt ma ne döntsük el. Előbb kérjünk még egy árajánlatot. Jó, kérek egy másik ajánlatot péntekig@D. A harmadik téma a vevőtalálkozó. Március 18-án tartjuk, legfeljebb 40 vendéggel. Ebben megegyeztünk a termet én foglalom le február 5-éig, és ki tartja az előadást. Azt még nem tudjuk, a következő alkalommal visszatérünk rá. Január 14-én délelőtt 10-kor találkozunk újra. Köszönöm, sziasztok!"
NEW=RAW.replace("@D"," – mondta Takács Dániel").replace("@P"," – mondta Molnár Péter"); OLD=RAW.replace("@D","").replace("@P","")
FP=re.search(r'private fun finalPrompt.*?\n    \}',open(B+"OfflinePipeline.kt",encoding="utf-8").read(),re.S).group(0)
def oq(s,c): return f"Részlet egy megbeszélésből: „{c}”\n\nEbben a mondatban valami eldöntetlen maradt: „{s}” Írd le egyetlen rövid kérdő mondatban, miről kell még dönteni. Nevezd meg a tárgyát, és csak a részletben elhangzott dolgokat használd („Legyen-e …?”, „Vegyünk-e …?”, „Melyik …?”, „Ki …?”). Csak a kérdést írd le."
print("### jeg3")
with litert_lm.Engine(sys.argv[1],backend=litert_lm.Backend.CPU(),max_num_tokens=8192,enable_ynnpack=False) as e:
    def ask(p,seed=3,n=900):
        with e.create_conversation(system_message=system,max_output_tokens=n,sampler_config=litert_lm.SamplerConfig(seed=seed,top_k=10,top_p=0.9,temperature=0.1)) as k:
            r=k.send_message(p); return r["content"][0]["text"]
    M=re.search(r'Style.MINUTES -> """(.*?)"""',st,re.S).group(1); M="\n".join(l.strip() for l in M.strip().splitlines())
    R="".join(re.findall(r'"((?:[^"\\]|\\.)*)"',re.search(r'const val RULES =(.*?)\n\n',st,re.S).group(1))).replace("\\n","\n")
    old="múlt időben, harmadik személyben, tárgyszerű mondatokban."
    assert old in M
    N1=M.replace(old,"rövid, egyszerű mondatokban, harmadik személyben. Ami ezután lesz, azt jövő vagy jelen időben írd („a találkozó május 3-án lesz”, „Nagy Éva péntekig elküldi”), ne múlt időben. A lehetőség maradjon feltételes („ha …, akkor …”). Lehetőleg a szövegben elhangzott szavakat használd.")
    JEG5="Kezdjük a heti megbeszélést. Jelen van Kelemen Judit, Barta László, Fekete Ádám és Vörös Eszter. Három témánk van: az új raktár, a céges autók és a tavaszi kiállítás. A költözést eredetileg február 9-ére terveztük, de a padló burkolása késik. Megállapodtunk, hogy február 23-án költözünk. Barta László megrendeli a teherautót január 20-áig. László közben jelezte, hogy a jövő héten szabadságon van, ezért ezt átveszi tőle Fekete Ádám. A határidő marad. Kelemen Judit január 15-ig elkészíti a leltárt. Attól tartunk, hogy a fűtés nem készül el időben, és akkor az érzékeny árut nem tudjuk átvinni. A második téma a céges autók. Két autónak márciusban lejár a műszaki vizsgája. Vörös Eszter február végéig időpontot foglal a szervizben. Felmerült, hogy vegyünk-e egy elektromos autót. Az ára 14 millió forint lenne. Erről ma nem döntöttünk. A harmadik a tavaszi kiállítás. Úgy döntöttünk, hogy részt veszünk rajta, legfeljebb 600 ezer forintos kerettel. Azt még nem tudjuk, ki fog a standon dolgozni. A következő megbeszélés január 13-án, délután két órakor lesz."
    for src_n,src in (("JEG3",NEW),("JEG5",JEG5)):
        for nm,m in (("REGI",M),("UJ",N1)):
            r=ask(m+R+"\n\n"+src,3,1400); k=re.search(r"Elhangzottak.*?(?=\*\*Határozat|$)",r,re.S)
            print("==",src_n,nm); print(k.group(0) if k else r)
