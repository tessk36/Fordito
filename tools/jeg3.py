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
    s=re.split(r"(?<=[.!?])\s+",NEW)
    H=re.split(r"(?<=[.!?])\s+","Felmerült, hogy vegyünk-e egy elektromos autót. Az ára 14 millió forint lenne. Erről ma nem döntöttünk. Előbb megvárjuk a pályázat kiírását. Felmerült az is, hogy legyen-e ingyenes szállítás. Katalin szerint 15 ezer forint felett kellene, szerintem ez drága nekünk. Hosszan beszéltünk róla, de nem jutottunk dűlőre, úgyhogy ezt nyitva hagyjuk. A kerékpártároló. Többen szeretnék az udvarra, mások a pincébe. A pince nedves, ott rozsdásodhatnak a biciklik. Ebben ma nem tudunk dönteni, kérdezzük meg a lakókat. Azt viszont még nem tudjuk, honnan lesz pénz a kapu javítására. És ami január végén is megmarad, azt felajánljuk az óvodának? Ezt majd akkor meglátjuk, most ne döntsünk róla.")
    U=re.compile("(még|azt|viszont) (még )?nem tudjuk|ne dönts|visszatérünk rá|nem (tudunk )?dönt|dűlőre",re.I)
    def v2(x,c): return f"Részlet egy megbeszélésből: „{c}”\n\nEbben a mondatban valami eldöntetlen maradt: „{x}” Írd le egyetlen rövid kérdésként, miről kell később dönteni. A kérdés a dologról szóljon, ne a döntésről: a „döntés” és a „visszatér” szót ne használd. Ha két lehetőség közül kell választani, mindkettőt írd le („Felújítsuk a régit, vagy vegyünk újat?”, „Legyen-e …?”, „Ki …?”). Csak a részletben elhangzott dolgokat használd. Csak a kérdést írd le."
    for L in (s,H):
        for i,x in enumerate(L):
            if U.search(x):
                for sd in (3,7): print("KERDES",x[:60],"| regi5:",ask(oq(x," ".join(L[max(0,i-5):i+2])),sd,60),"| uj5:",ask(v2(x," ".join(L[max(0,i-5):i+2])),sd,60))
