package com.storyweaver.app
import androidx.room.*
import kotlinx.coroutines.flow.Flow
@Entity data class World(@PrimaryKey val id:String,val name:String,val setting:String)
@Entity(primaryKeys=["worldId","id"]) data class Character(val worldId:String,val id:String,val name:String,val persona:String,val avatar:String)
@Entity data class Turn(@PrimaryKey val id:String,val worldId:String,val parent:String?,val player:String,val reply:String,val created:Long)
@Entity data class Head(@PrimaryKey val worldId:String,val turnId:String?)
@Entity(primaryKeys=["worldId","turnId"]) data class StateSnapshot(val worldId:String,val turnId:String,val playerJson:String,val npcJson:String,val worldJson:String,val sourceChapter:String?)
@Dao interface Store {
 @Query("SELECT * FROM World ORDER BY name") fun worlds():Flow<List<World>>
 @Query("SELECT * FROM Character WHERE worldId=:world") fun characters(world:String):Flow<List<Character>>
 @Query("SELECT * FROM Turn WHERE worldId=:world ORDER BY created") fun turns(world:String):Flow<List<Turn>>
 @Query("SELECT * FROM Head WHERE worldId=:world") fun observeHead(world:String):Flow<Head?>
 @Query("SELECT * FROM Head WHERE worldId=:world") suspend fun head(world:String):Head?
 @Query("SELECT * FROM Turn WHERE id=:id AND worldId=:world") suspend fun turn(world:String,id:String):Turn?
 @Query("SELECT * FROM StateSnapshot WHERE worldId=:world AND turnId=:id") suspend fun snapshot(world:String,id:String):StateSnapshot?
 @Insert suspend fun addSnapshot(snapshot:StateSnapshot)
 @Transaction suspend fun commitSnapshot(turn:Turn,state:StateSnapshot){require(state.worldId==turn.worldId&&state.turnId==turn.id);commit(turn);addSnapshot(state)}
 @Transaction suspend fun jumpToSource(expectedHead:String?,root:Turn,state:StateSnapshot){require(root.parent==null&&state.worldId==root.worldId&&state.turnId==root.id&&state.sourceChapter!=null);check(head(root.worldId)?.turnId==expectedHead){"剧情分支已改变"};addTurn(root);addSnapshot(state);setHead(Head(root.worldId,root.id))}
 @Insert suspend fun addWorld(world:World)
 @Insert suspend fun addCharacters(characters:List<Character>)
 @Insert suspend fun addTurn(turn:Turn)
 @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun setHead(head:Head)
 @Transaction suspend fun importWorld(world:World,characters:List<Character>){addWorld(world);addCharacters(characters)}
 @Transaction suspend fun commit(turn:Turn){check(head(turn.worldId)?.turnId==turn.parent){"剧情分支已改变"};addTurn(turn);setHead(Head(turn.worldId,turn.id))}
 @Transaction suspend fun checkout(world:String,id:String?){require(id==null || turn(world,id)!=null);setHead(Head(world,id))}
}
@Database(entities=[World::class,Character::class,Turn::class,Head::class,StateSnapshot::class],version=2,exportSchema=false) abstract class WeaverDb:RoomDatabase(){abstract fun store():Store}
val MIGRATION_1_2=object:androidx.room.migration.Migration(1,2){override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase){db.execSQL("CREATE TABLE IF NOT EXISTS `StateSnapshot` (`worldId` TEXT NOT NULL, `turnId` TEXT NOT NULL, `playerJson` TEXT NOT NULL, `npcJson` TEXT NOT NULL, `worldJson` TEXT NOT NULL, `sourceChapter` TEXT, PRIMARY KEY(`worldId`, `turnId`))")}}
fun openWeaverDb(context:android.content.Context)=Room.databaseBuilder(context.applicationContext,WeaverDb::class.java,"weaver.db").addMigrations(MIGRATION_1_2).build()
