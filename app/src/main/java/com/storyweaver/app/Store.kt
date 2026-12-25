package com.storyweaver.app
import androidx.room.*
import kotlinx.coroutines.flow.Flow
@Entity data class World(@PrimaryKey val id:String,val name:String,val setting:String)
@Entity(primaryKeys=["worldId","id"]) data class Character(val worldId:String,val id:String,val name:String,val persona:String,val avatar:String)
@Entity data class Turn(@PrimaryKey val id:String,val worldId:String,val parent:String?,val player:String,val reply:String,val created:Long)
@Entity data class Head(@PrimaryKey val worldId:String,val turnId:String?)
@Dao interface Store {
 @Query("SELECT * FROM World ORDER BY name") fun worlds():Flow<List<World>>
 @Query("SELECT * FROM Character WHERE worldId=:world") fun characters(world:String):Flow<List<Character>>
 @Query("SELECT * FROM Turn WHERE worldId=:world ORDER BY created") fun turns(world:String):Flow<List<Turn>>
 @Query("SELECT * FROM Head WHERE worldId=:world") fun observeHead(world:String):Flow<Head?>
 @Query("SELECT * FROM Head WHERE worldId=:world") suspend fun head(world:String):Head?
 @Query("SELECT * FROM Turn WHERE id=:id AND worldId=:world") suspend fun turn(world:String,id:String):Turn?
 @Insert suspend fun addWorld(world:World)
 @Insert suspend fun addCharacters(characters:List<Character>)
 @Insert suspend fun addTurn(turn:Turn)
 @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun setHead(head:Head)
 @Transaction suspend fun importWorld(world:World,characters:List<Character>){addWorld(world);addCharacters(characters)}
 @Transaction suspend fun commit(turn:Turn){check(head(turn.worldId)?.turnId==turn.parent){"剧情分支已改变"};addTurn(turn);setHead(Head(turn.worldId,turn.id))}
 @Transaction suspend fun checkout(world:String,id:String?){require(id==null || turn(world,id)!=null);setHead(Head(world,id))}
}
@Database(entities=[World::class,Character::class,Turn::class,Head::class],version=1,exportSchema=false) abstract class WeaverDb:RoomDatabase(){abstract fun store():Store}