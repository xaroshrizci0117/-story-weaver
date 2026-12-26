package com.storyweaver.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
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
import kotlinx.coroutines.flow.Flow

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
    val sourceChapter: String?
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

@Dao
interface Store {
    @Query("SELECT * FROM World ORDER BY name")
    fun worlds(): Flow<List<World>>

    @Query("SELECT * FROM Character WHERE worldId = :world ORDER BY name")
    fun characters(world: String): Flow<List<Character>>

    @Query("SELECT * FROM Turn WHERE worldId = :world ORDER BY created")
    fun turns(world: String): Flow<List<Turn>>

    @Query("SELECT * FROM Head WHERE worldId = :world")
    fun observeHead(world: String): Flow<Head?>

    @Query("SELECT * FROM Head WHERE worldId = :world")
    suspend fun head(world: String): Head?

    @Query("SELECT * FROM Turn WHERE id = :id AND worldId = :world")
    suspend fun turn(world: String, id: String): Turn?

    @Query("SELECT * FROM StateSnapshot WHERE worldId = :world AND turnId = :id")
    suspend fun snapshot(world: String, id: String): StateSnapshot?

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
    suspend fun checkout(world: String, id: String?) {
        require(id == null || turn(world, id) != null)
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
        UsageRecord::class
    ],
    version = 3,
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

fun openWeaverDb(context: Context): WeaverDb =
    Room.databaseBuilder(context.applicationContext, WeaverDb::class.java, "weaver.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
        .build()
