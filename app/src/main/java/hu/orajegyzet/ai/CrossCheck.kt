package hu.orajegyzet.ai

/**
 * Célzott ellenőrzés a kész összefoglalón (1.4.4, korábban az OfflinePipeline része). Android nélkül, így a teljes lánc
 * tesztelhető. A [log] minden lépést megkap, hogy telefonon is látszódjon, melyik kérdésre mit felelt a modell.
 */
object CrossCheck {
    suspend fun run(
        summary: String, source: String,
        ask: suspend (String, Int) -> String?,
        acceptQuestion: (String) -> Boolean,
        log: (String) -> Unit = {}
    ): String {
        var out = summary
        val names = (SpellFix.names(source) + SummaryTidy.tasks(out).map { it.person }).distinct()
        log("Nevek: ${names.joinToString()}")
        val digit = { s: String? -> s?.firstOrNull { it.isDigit() } }

        // 0. Megszólításból ismert vállalás, amely kimaradt (1.4.7): „Dani, mi a helyzet? … Jó, kérek egy ajánlatot péntekig.”
        for (c in Speakers.commitments(source)) {
            val covered = SummaryTidy.tasks(out).any { it.person == c.person && (SummaryTidy.mentions(c.sentence, it.task) || SummaryTidy.sameJob(it, c)) }
            log("Vállalás: ${c.line}${if (covered) " (megvan)" else " (pótolva)"}")
            if (!covered) out = SummaryTidy.addTask(out, c.line)
        }
        // 1. Kimondott átadás („ezt átveszi tőle X”): ehhez nem kell modell
        val settled = mutableSetOf<String>()
        for (h in SummaryTidy.statedHandovers(source, names)) {
            val t = SummaryTidy.taskHandedOver(out, h)
            log("Kimondott átadás: „${h.sentence}” → ${h.owner}; feladat: ${t?.line ?: "nincs ilyen sor"}")
            if (t != null) { out = SummaryTidy.reassign(out, t, h.owner, note = true); settled += h.sentence }
        }
        // 2. Ugyanaz a feladat két embernél
        for (d in SummaryTidy.duplicateTasks(out).take(4)) {
            val a = ask(SummaryStyles.ownerPrompt(source, d.task, d.personA, d.personB), 5)
            log("Kettős feladat: ${d.task} (1 ${d.personA}, 2 ${d.personB}) → $a")
            when (digit(a)) {
                '1' -> out = SummaryTidy.removeLine(out, d.lineB)
                '2' -> out = SummaryTidy.removeLine(out, d.lineA)
                else -> Unit
            }
        }
        // 3. Körülírt átadás: a modell ismeri fel, és külön kérdés erősíti meg
        for ((sentence, context) in SummaryTidy.handovers(source).filter { it.first !in settled }.take(4)) {
            val answer = ask(SummaryStyles.handoverPrompt(sentence, context), 60)
            val owner = answer?.let { SummaryTidy.newOwner(it, names) }
            log("Átadás? „$sentence” → $answer → ${owner ?: "nincs új felelős"}")
            if (owner == null) continue
            for (t in SummaryTidy.tasks(out).filter { it.person != owner && SummaryTidy.mentions(context, it.task) }.take(3)) {
                val who = ask(SummaryStyles.ownerPrompt(context, t.task, t.person, owner), 5)
                log("Kié: ${t.task} (1 ${t.person}, 2 $owner) → $who")
                if (digit(who) == '2') out = SummaryTidy.reassign(out, t, owner, note = true)
            }
        }
        // 4. Kimondottan nyitva hagyott kérdések
        for ((sentence, context) in SummaryTidy.undecided(source).take(8)) {
            val q = ask(SummaryStyles.openQuestionPrompt(sentence, context), 60)
            val ok = q != null && acceptQuestion(q)
            log("Nyitott: „$sentence” → $q${if (ok) "" else " (elvetve)"}")
            if (ok) out = SummaryTidy.addQuestion(out, q!!)
        }
        return out
    }
}
