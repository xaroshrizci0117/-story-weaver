package com.storyweaver.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** Marks the chapter root of a jump that landed outside the current chapter's continuity. */
const val ARRIVAL_OUT_OF_NOWHERE = "out_of_nowhere"

@Entity
data class World(
    @PrimaryKey val id: String,
    val name: String,
    val setting: String
)

@Entity(primaryKeys = ["worldId", "id"])
data class Character(
    val worldId: String,
    val id: String,
    val name: String,
    val persona: String,
    val avatar: String
)

@Entity
data class Turn(
    @PrimaryKey val id: String,
    val worldId: String,
    val parent: String?,
    val player: String,
    val reply: String,
    val created: Long
)

@Entity
data class Head(
    @PrimaryKey val worldId: String,
    val turnId: String?
)

@Entity(primaryKeys = ["worldId", "turnId"])
data class StateSnapshot(
    val worldId: String,
    val turnId: String,
    val playerJson: String,
    val npcJson: String,
    val worldJson: String,
    val sourceChapter: String?,
    val arrival: String? = null
)

@Entity
data class FriendMessage(
    @PrimaryKey val id: String,
    val worldId: String,
    val nodeId: String?,
    val characterId: String,
    val role: String, // "user" | "assistant"
    val content: String,
    val isProactive: Boolean,
    val isRead: Boolean,
    val created: Long
)

@Entity
data class UsageRecord(
    @PrimaryKey val id: String,
    val providerId: String,
    val providerName: String,
    val model: String,
    val task: String,
    val promptTokens: Int,
    val completionTokens: Int,
    val durationMs: Long,
    val success: Boolean,
    val error: String,
    val created: Long
)

@Entity(primaryKeys = ["worldId", "chapterKey"])
data class TimelineDivergence(
    val worldId: String,
    val chapterKey: String,
    val chapterIndex: Int,
    val summary: String,
    val revision: Long,
    val updatedAt: Long
)

@Entity(primaryKeys = ["worldId", "chapterKey"])
data class RewrittenChapter(
    val worldId: String,
    val chapterKey: String,
    val chapterIndex: Int,
    val rewrittenTitle: String,
    val content: String,
    val basedOnRevision: Long,
    val updatedAt: Long
)

data class RewrittenChapterMeta(
    val worldId: String,
    val chapterKey: String,
    val chapterIndex: Int,
    val rewrittenTitle: String,
    val basedOnRevision: Long,
    val updatedAt: Long
)

// Keep each SQLite cursor row small even when a chapter occupies several MB.
data class TurnPreview(@Embedded val turn: Turn, val replyBytes: Int)

@Dao
interface Store {
    @Query("SELECT * FROM World ORDER BY name")
    fun worlds(): Flow<List<World>>

    @Query("SELECT * FROM Character WHERE worldId = :world ORDER BY name")
    fun characters(world: String): Flow<List<Character>>

    @Query("""SELECT id, worldId, parent, player, created, length(CAST(reply AS BLOB)) AS replyBytes,
              CASE WHEN length(CAST(reply AS BLOB)) <= 262144 THEN reply ELSE '' END AS reply
              FROM Turn WHERE worldId = :world ORDER BY created""")
    fun observeTurnPreviews(world: String): Flow<List<TurnPreview>>

    @Query("SELECT substr(CAST(reply AS BLOB), :offset + 1, 262144) FROM Turn WHERE worldId = :world AND id = :id")
    suspend fun replyChunk(world: String, id: String, offset: Int): ByteArray?

    fun turns(world: String): Flow<List<Turn>> {
        // Turn rows are immutable. Reuse hydrated chapters across head/turn changes.
        val chapters = mutableMapOf<String, Turn>()
        return observeTurnPreviews(world).map { rows ->
            rows.mapNotNull { (turn, size) ->
                if (size <= 262144) turn else chapters.getOrPut(turn.id) {
                    val bytes = ByteArray(size)
                    var offset = 0
                    while (offset < size) {
                        val chunk = replyChunk(world, turn.id, offset)
                        if (chunk == null || chunk.isEmpty()) return@mapNotNull null
                        chunk.copyInto(bytes, offset)
                        offset += chunk.size
                    }
                    turn.copy(reply = bytes.toString(Charsets.UTF_8))
                }
            }
        }.flowOn(Dispatchers.IO)
    }

    @Query("SELECT * FROM Head WHERE worldId = :world")
    fun observeHead(world: String): Flow<Head?>

    @Query("SELECT * FROM Head WHERE worldId = :world")
    suspend fun head(world: String): Head?

    @Query("SELECT id, worldId, parent, player, substr(reply, -3500) AS reply, created FROM Turn WHERE id = :id AND worldId = :world")
    suspend fun historyTurn(world: String, id: String): Turn?

    @Query("SELECT * FROM StateSnapshot WHERE worldId = :world AND turnId = :id")
    suspend fun snapshot(world: String, id: String): StateSnapshot?

    @Query("""SELECT s.* FROM StateSnapshot s JOIN Head h
              ON h.worldId = s.worldId AND h.turnId = s.turnId WHERE h.worldId = :world""")
    fun observeCurrentSnapshot(world: String): Flow<StateSnapshot?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun ensureCharacter(character: Character)

    @Transaction
    suspend fun befriend(world: String, node: String, character: Character) {
        require(character.worldId == world)
        check(head(world)?.turnId == node) { "当前分支已改变" }
        if (character.id.startsWith("dyn_")) ensureCharacter(character)
        val state = snapshot(world, node) ?: StateSnapshot(world, node, "{}", "{}", "{}", null)
        val npcs = JSONObject(state.npcJson)
        val key = if (npcs.optJSONObject(character.id) != null) character.id else character.name
        val relation = npcs.optJSONObject(key) ?: JSONObject()
        npcs.put(key, relation.put("friend", true))
        addSnapshot(state.copy(npcJson = npcs.toString()))
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSnapshot(snapshot: StateSnapshot)

    @Insert
    suspend fun addWorld(world: World)

    @Query("DELETE FROM World WHERE id = :worldId")
    suspend fun deleteWorld(worldId: String)

    @Query("DELETE FROM Character WHERE worldId = :worldId")
    suspend fun deleteCharactersByWorld(worldId: String)

    @Query("DELETE FROM Turn WHERE worldId = :worldId")
    suspend fun deleteTurnsByWorld(worldId: String)

    @Query("DELETE FROM Head WHERE worldId = :worldId")
    suspend fun deleteHeadByWorld(worldId: String)

    @Query("DELETE FROM StateSnapshot WHERE worldId = :worldId")
    suspend fun deleteSnapshotsByWorld(worldId: String)

    @Query("DELETE FROM FriendMessage WHERE worldId = :worldId")
    suspend fun deleteFriendMessagesByWorld(worldId: String)

    // Worldline divergences & rewritten chapters (original source files remain intact on disk)
    @Query("SELECT * FROM TimelineDivergence WHERE worldId = :world ORDER BY chapterIndex ASC")
    fun observeDivergences(world: String): Flow<List<TimelineDivergence>>

    @Query("SELECT * FROM TimelineDivergence WHERE worldId = :world AND chapterIndex < :chapterIndex ORDER BY chapterIndex ASC")
    suspend fun upstreamDivergences(world: String, chapterIndex: Int): List<TimelineDivergence>

    @Query("SELECT * FROM TimelineDivergence WHERE worldId = :world AND chapterIndex <= :chapterIndex ORDER BY chapterIndex ASC")
    suspend fun activeDivergencesUpTo(world: String, chapterIndex: Int): List<TimelineDivergence>

    @Query("SELECT * FROM TimelineDivergence WHERE worldId = :world AND chapterKey = :chapterKey")
    suspend fun divergenceForChapter(world: String, chapterKey: String): TimelineDivergence?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDivergence(divergence: TimelineDivergence)

    @Query("DELETE FROM TimelineDivergence WHERE worldId = :world AND chapterIndex > :chapterIndex")
    suspend fun deleteDivergencesAfter(world: String, chapterIndex: Int)

    @Query("DELETE FROM TimelineDivergence WHERE worldId = :world")
    suspend fun deleteDivergencesByWorld(world: String)

    @Query("""SELECT worldId, chapterKey, chapterIndex, rewrittenTitle, basedOnRevision, updatedAt
              FROM RewrittenChapter WHERE worldId = :world ORDER BY chapterIndex ASC""")
    fun observeRewrittenChapterMeta(world: String): Flow<List<RewrittenChapterMeta>>

    @Query("SELECT * FROM RewrittenChapter WHERE worldId = :world AND chapterKey = :chapterKey")
    suspend fun rewrittenChapter(world: String, chapterKey: String): RewrittenChapter?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRewrittenChapter(chapter: RewrittenChapter)

    @Query("DELETE FROM RewrittenChapter WHERE worldId = :world AND chapterIndex > :chapterIndex")
    suspend fun deleteRewrittenChaptersAfter(world: String, chapterIndex: Int)

    @Query("DELETE FROM RewrittenChapter WHERE worldId = :world")
    suspend fun deleteRewrittenChaptersByWorld(world: String)

    @Transaction
    suspend fun recordDivergence(
        worldId: String,
        chapterKey: String,
        chapterIndex: Int,
        summary: String,
        revision: Long = System.currentTimeMillis()
    ) {
        upsertDivergence(
            TimelineDivergence(
                worldId = worldId,
                chapterKey = chapterKey,
                chapterIndex = chapterIndex,
                summary = summary,
                revision = revision,
                updatedAt = revision
            )
        )
        // Re-intervening at an earlier chapter supersedes later interventions and cached rewrites.
        deleteDivergencesAfter(worldId, chapterIndex)
        deleteRewrittenChaptersAfter(worldId, chapterIndex)
    }

    @Transaction
    suspend fun resetWorldlineToCanon(worldId: String) {
        deleteRewrittenChaptersByWorld(worldId)
        deleteDivergencesByWorld(worldId)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addCharacters(characters: List<Character>)

    @Insert
    suspend fun addTurn(turn: Turn)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setHead(head: Head)

    // Friend Messages (Room-backed, branch-isolated)
    @Query("SELECT * FROM FriendMessage WHERE worldId = :world ORDER BY created ASC")
    fun observeFriendMessages(world: String): Flow<List<FriendMessage>>

    @Query("SELECT * FROM FriendMessage WHERE worldId = :world AND characterId = :characterId ORDER BY created ASC")
    fun observeFriendMessagesForCharacter(world: String, characterId: String): Flow<List<FriendMessage>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFriendMessage(message: FriendMessage)

    @Query("UPDATE FriendMessage SET isRead = 1 WHERE worldId = :world AND characterId = :characterId AND isRead = 0")
    suspend fun markFriendRead(world: String, characterId: String)

    // Usage Statistics
    @Query("SELECT * FROM UsageRecord ORDER BY created DESC LIMIT 500")
    fun observeUsageRecords(): Flow<List<UsageRecord>>

    @Insert
    suspend fun addUsageRecord(record: UsageRecord)

    @Query("DELETE FROM UsageRecord")
    suspend fun clearUsageRecords()

    @Transaction
    suspend fun importWorld(world: World, characters: List<Character>) {
        addWorld(world)
        addCharacters(characters)
    }

    @Transaction
    suspend fun deleteWorldCascade(worldId: String) {
        deleteRewrittenChaptersByWorld(worldId)
        deleteDivergencesByWorld(worldId)
        deleteFriendMessagesByWorld(worldId)
        deleteSnapshotsByWorld(worldId)
        deleteHeadByWorld(worldId)
        deleteTurnsByWorld(worldId)
        deleteCharactersByWorld(worldId)
        deleteWorld(worldId)
    }

    @Transaction
    suspend fun commit(turn: Turn) {
        check(head(turn.worldId)?.turnId == turn.parent) { "剧情分支已改变，请重试" }
        addTurn(turn)
        setHead(Head(turn.worldId, turn.id))
    }

    @Transaction
    suspend fun commitSnapshot(turn: Turn, state: StateSnapshot) {
        require(state.worldId == turn.worldId && state.turnId == turn.id)
        commit(turn)
        addSnapshot(state)
    }

    @Transaction
    suspend fun jumpToSource(expectedHead: String?, root: Turn, state: StateSnapshot) {
        require(root.parent == null && state.worldId == root.worldId && state.turnId == root.id && state.sourceChapter != null)
        check(head(root.worldId)?.turnId == expectedHead) { "剧情分支已改变，请重试" }
        addTurn(root)
        addSnapshot(state)
        setHead(Head(root.worldId, root.id))
    }

    @Transaction
    suspend fun forkParagraph(expectedHead: String?, originalId: String, prefix: Turn) {
        val world = prefix.worldId
        check(head(world)?.turnId == expectedHead) { "剧情分支已改变，请重试" }
        val original = requireNotNull(historyTurn(world, originalId))
        require(prefix.parent == original.parent)
        val originalState = snapshot(world, originalId)
        // End-of-turn state may describe later paragraphs. Inherit the state before this turn.
        val before = original.parent?.let { snapshot(world, it) }
            ?: originalState?.takeIf { original.parent == null && it.sourceChapter != null && original.player.isEmpty() }
        addTurn(prefix)
        addSnapshot(StateSnapshot(world, prefix.id, before?.playerJson ?: "{}", before?.npcJson ?: "{}",
            before?.worldJson ?: "{}", originalState?.sourceChapter ?: before?.sourceChapter))
        setHead(Head(world, prefix.id))
    }

    @Transaction
    suspend fun checkout(world: String, id: String?) {
        require(id == null || historyTurn(world, id) != null)
        setHead(Head(world, id))
    }

    @Transaction
    suspend fun updateSnapshotInPlace(world: String, turnId: String, state: StateSnapshot) {
        require(state.worldId == world && state.turnId == turnId)
        addSnapshot(state)
    }
}

@Database(
    entities = [
        World::class,
        Character::class,
        Turn::class,
        Head::class,
        StateSnapshot::class,
        FriendMessage::class,
        UsageRecord::class,
        TimelineDivergence::class,
        RewrittenChapter::class
    ],
    version = 5,
    exportSchema = false
)
abstract class WeaverDb : RoomDatabase() {
    abstract fun store(): Store
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `StateSnapshot` (" +
                "`worldId` TEXT NOT NULL, " +
                "`turnId` TEXT NOT NULL, " +
                "`playerJson` TEXT NOT NULL, " +
                "`npcJson` TEXT NOT NULL, " +
                "`worldJson` TEXT NOT NULL, " +
                "`sourceChapter` TEXT, " +
                "PRIMARY KEY(`worldId`, `turnId`))"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `FriendMessage` (" +
                "`id` TEXT NOT NULL, " +
                "`worldId` TEXT NOT NULL, " +
                "`nodeId` TEXT, " +
                "`characterId` TEXT NOT NULL, " +
                "`role` TEXT NOT NULL, " +
                "`content` TEXT NOT NULL, " +
                "`isProactive` INTEGER NOT NULL, " +
                "`isRead` INTEGER NOT NULL, " +
                "`created` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `UsageRecord` (" +
                "`id` TEXT NOT NULL, " +
                "`providerId` TEXT NOT NULL, " +
                "`providerName` TEXT NOT NULL, " +
                "`model` TEXT NOT NULL, " +
                "`task` TEXT NOT NULL, " +
                "`promptTokens` INTEGER NOT NULL, " +
                "`completionTokens` INTEGER NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, " +
                "`success` INTEGER NOT NULL, " +
                "`error` TEXT NOT NULL, " +
                "`created` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `StateSnapshot` ADD COLUMN `arrival` TEXT")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `TimelineDivergence` (" +
                "`worldId` TEXT NOT NULL, " +
                "`chapterKey` TEXT NOT NULL, " +
                "`chapterIndex` INTEGER NOT NULL, " +
                "`summary` TEXT NOT NULL, " +
                "`revision` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`worldId`, `chapterKey`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `RewrittenChapter` (" +
                "`worldId` TEXT NOT NULL, " +
                "`chapterKey` TEXT NOT NULL, " +
                "`chapterIndex` INTEGER NOT NULL, " +
                "`rewrittenTitle` TEXT NOT NULL, " +
                "`content` TEXT NOT NULL, " +
                "`basedOnRevision` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`worldId`, `chapterKey`))"
        )
    }
}

fun openWeaverDb(context: Context): WeaverDb =
    Room.databaseBuilder(context.applicationContext, WeaverDb::class.java, "weaver.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
        .build()
