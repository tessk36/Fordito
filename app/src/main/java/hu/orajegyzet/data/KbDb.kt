package hu.orajegyzet.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Egy dokumentum adatlapja (1.5.2). A dokumentum egyszer van meg, de több témához és projekthez is köthető. */
@Entity(tableName = "kb_docs")
data class DocEntity(
    @PrimaryKey val id: String,
    val title: String,
    val kind: String,
    val number: String,
    val docDate: String,
    val validFrom: String,
    val about: String,
    val fileName: String,
    val sha: String,
    val parts: Int,
    val addedAt: Long,
    val archived: Boolean,
    /** A felhasználó jóváhagyta az adatlapot; addig a Besorolatlan listában van. */
    val confirmed: Boolean,
    /** Az eredeti fájl helye a telefonon, ha onnan megnyitható (1.5.3). */
    @ColumnInfo(defaultValue = "") val uri: String = "",
    /** Kiküldhetőség (1.6.0), lásd [Level]. */
    @ColumnInfo(defaultValue = "0") val level: Int = Level.INTERNAL
)

/** Mi mehet a Geminihez. A jogszabály nyilvános, a szabályozó belső, az IBSZ szigorúan belső. */
object Level {
    const val PUBLIC = 0
    /** Csak anonimizálva, a felhasználó által jóváhagyott táblával. */
    const val INTERNAL = 1
    /** Soha. */
    const val STRICT = 2
    val NAMES = listOf("Nyilvános", "Belső", "Szigorúan belső")
    val ABOUT = listOf("Mehet a Geminihez, a neveket elrejtve.", "Csak anonimizálva mehet, miután átnézted és jóváhagytad a táblát.", "Soha nem megy ki, mindig a telefonon futó Gemma válaszol.")
}

@Entity(tableName = "kb_parts", primaryKeys = ["docId", "ord"])
data class DocPart(val docId: String, val ord: Int, val section: String, val text: String)

@Entity(tableName = "kb_topics")
data class TopicEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

/** kind: „topic” vagy „project” */
@Entity(tableName = "kb_links", primaryKeys = ["docId", "kind", "targetId"])
data class DocLink(val docId: String, val kind: String, val targetId: String)

@Dao
interface KbDao {
    @Query("SELECT * FROM kb_docs ORDER BY addedAt DESC") fun docs(): Flow<List<DocEntity>>
    @Query("SELECT * FROM kb_docs") suspend fun docsOnce(): List<DocEntity>
    @Query("SELECT * FROM kb_topics ORDER BY name COLLATE NOCASE") fun topics(): Flow<List<TopicEntity>>
    @Query("SELECT * FROM kb_topics") suspend fun topicsOnce(): List<TopicEntity>
    @Query("SELECT * FROM kb_links") fun links(): Flow<List<DocLink>>
    @Query("SELECT * FROM kb_links WHERE docId = :docId") suspend fun linksOf(docId: String): List<DocLink>
    @Query("SELECT * FROM kb_parts WHERE docId = :docId ORDER BY ord") suspend fun parts(docId: String): List<DocPart>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDoc(d: DocEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putParts(p: List<DocPart>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putLinks(l: List<DocLink>)
    @Insert suspend fun addTopic(t: TopicEntity): Long

    @Query("SELECT * FROM kb_parts WHERE docId = :docId AND ord IN (:ords)") suspend fun someParts(docId: String, ords: List<Int>): List<DocPart>
    @Query("SELECT COUNT(*) FROM kb_parts") suspend fun partRows(): Int

    @Query("DELETE FROM kb_docs WHERE id = :id") suspend fun dropDoc(id: String)
    @Query("DELETE FROM kb_parts WHERE docId = :id") suspend fun dropParts(id: String)
    @Query("DELETE FROM kb_links WHERE docId = :id") suspend fun dropLinks(id: String)
    @Query("DELETE FROM kb_topics WHERE id NOT IN (SELECT CAST(targetId AS INTEGER) FROM kb_links WHERE kind = 'topic')") suspend fun dropEmptyTopics()
    @Query("DELETE FROM kb_docs") suspend fun clearDocs()
    @Query("DELETE FROM kb_parts") suspend fun clearParts()
    @Query("DELETE FROM kb_links") suspend fun clearLinks()
    @Query("DELETE FROM kb_topics") suspend fun clearTopics()

    @Transaction suspend fun add(d: DocEntity, p: List<DocPart>, l: List<DocLink>) { dropParts(d.id); putDoc(d); putParts(p); putLinks(l) }
    @Transaction suspend fun update(d: DocEntity, l: List<DocLink>) { putDoc(d); dropLinks(d.id); putLinks(l); dropEmptyTopics() }
    @Transaction suspend fun delete(id: String) { dropParts(id); dropLinks(id); dropDoc(id); dropEmptyTopics() }
    @Transaction suspend fun clear() { clearParts(); clearLinks(); clearTopics(); clearDocs() }
}

/** Szó szerint a Room által várt utasítások; a Release152Test az exportált sémával veti össze. */
val KB_SQL = listOf(
    "CREATE TABLE IF NOT EXISTS `kb_docs` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `kind` TEXT NOT NULL, `number` TEXT NOT NULL, `docDate` TEXT NOT NULL, `validFrom` TEXT NOT NULL, `about` TEXT NOT NULL, `fileName` TEXT NOT NULL, `sha` TEXT NOT NULL, `parts` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `confirmed` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE TABLE IF NOT EXISTS `kb_parts` (`docId` TEXT NOT NULL, `ord` INTEGER NOT NULL, `section` TEXT NOT NULL, `text` TEXT NOT NULL, PRIMARY KEY(`docId`, `ord`))",
    "CREATE TABLE IF NOT EXISTS `kb_topics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `kb_links` (`docId` TEXT NOT NULL, `kind` TEXT NOT NULL, `targetId` TEXT NOT NULL, PRIMARY KEY(`docId`, `kind`, `targetId`))"
)

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) = KB_SQL.forEach(db::execSQL)
}

/** A keresőindex (1.5.3) a Room sémáján kívül van. Az oszlop neve nem lehet docId: az FTS4-ben az foglalt szó (docid). */
const val KB_INDEX_SQL = "CREATE VIRTUAL TABLE IF NOT EXISTS kb_index USING fts4(src, ord, terms, notindexed=src, notindexed=ord)"

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE `kb_docs` ADD COLUMN `uri` TEXT NOT NULL DEFAULT ''")
}

const val KB_LOCAL_SQL = "ALTER TABLE `kb_docs` ADD COLUMN `localOnly` INTEGER NOT NULL DEFAULT 0"

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(KB_LOCAL_SQL)
}

/** A korábban belsőnek jelölt irat szigorúan belső lesz, minden más belső: frissítéskor semmi nem válik küldhetővé. */
val KB_LEVEL_SQL = listOf("ALTER TABLE `kb_docs` RENAME COLUMN `localOnly` TO `level`", "UPDATE `kb_docs` SET `level` = CASE WHEN `level` = 1 THEN 2 ELSE 1 END")

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) = KB_LEVEL_SQL.forEach(db::execSQL)
}

/** Új telepítésnél és frissítésnél is létrejön az index. */
val KB_INDEX_CALLBACK = object : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) = db.execSQL(KB_INDEX_SQL)
}
