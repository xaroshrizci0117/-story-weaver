package com.storyweaver.app
import android.os.Bundle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.layout.ContentScale
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.room.Room
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import org.json.*
import java.util.UUID
class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val db=openWeaverDb(applicationContext);setContent{Weaver(db.store())}}
}
private class ModelConfig(context: Context) {
 private val prefs=context.getSharedPreferences("model_config",Context.MODE_PRIVATE)
 private fun secret():SecretKey {
  val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
  return (ks.getKey("weaver_api_v1",null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
   init(KeyGenParameterSpec.Builder("weaver_api_v1",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
  }.generateKey()
 }
 fun saveTaskModels(friend:String,state:String){check(prefs.edit().putString("friend_model",friend.trim()).putString("state_model",state.trim()).commit()){"任务模型保存失败"}}
 fun saveReading(size:Int,line:Int,spacing:Float){prefs.edit().putString("font_size",size.toString()).putString("line_height",line.toString()).putString("letter_spacing",spacing.toString()).apply()}
 fun bookmarks(world:String):Set<String> = prefs.getStringSet("bookmarks_"+world,emptySet())?.toSet()?:emptySet()
 fun saveBookmarks(world:String,ids:Set<String>){check(prefs.edit().putStringSet("bookmarks_"+world,ids).commit()){"书签保存失败"}}
 fun saveWorld(id:String){prefs.edit().putString("world",id).apply()}
 fun read(name:String, fallback:String="")=prefs.getString(name,fallback)?:fallback
 fun readKey():String {
  val saved=read("secret");if(saved.isEmpty())return ""
  val parts=saved.split(":");val cipher=Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(Cipher.DECRYPT_MODE,secret(),GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)))
  return String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),Charsets.UTF_8)
 }
 fun save(base:String,key:String,model:String){
  val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,secret())
  val encoded=Base64.encodeToString(cipher.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(key.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
  check(prefs.edit().putString("base",base).putString("model",model).putString("secret",encoded).commit()){"配置保存失败"}
 }
}
@Composable fun Weaver(store:Store){
 val context=LocalContext.current
 val config=remember(context){ModelConfig(context)}
 val restoredKey=remember(config){runCatching{config.readKey()}}

 var tab by rememberSaveable{mutableIntStateOf(1)};var theme by remember{mutableIntStateOf(0)};val scope=rememberCoroutineScope();val worlds by store.worlds().collectAsState(initial=emptyList());var world by remember{mutableStateOf<World?>(null)};var selectedWorldId by rememberSaveable{mutableStateOf(config.read("world"))};LaunchedEffect(worlds,selectedWorldId){if(world?.id!=selectedWorldId)world=worlds.firstOrNull{it.id==selectedWorldId}};LaunchedEffect(world?.id){world?.id?.let{selectedWorldId=it;config.saveWorld(it)}};var name by remember{mutableStateOf("")};var input by remember{mutableStateOf("")};var base by remember{mutableStateOf(config.read("base","https://api.openai.com/v1"))};var key by remember{mutableStateOf(restoredKey.getOrDefault(""))};var model by remember{mutableStateOf(config.read("model"))};var friendModel by remember{mutableStateOf(config.read("friend_model"))};var stateModel by remember{mutableStateOf(config.read("state_model"))};var models by remember{mutableStateOf(emptyList<String>())};var status by remember{mutableStateOf(if(restoredKey.isFailure)"密钥读取失败，请重新配置" else "")};var busy by remember{mutableStateOf(false)};var generation by remember{mutableStateOf<Job?>(null)};var preview by remember{mutableStateOf("")}
 val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)scope.launch{busy=true;try{world=importPackage(context,uri,store);selectedWorldId=world?.id.orEmpty();status="导入成功";tab=0}catch(e:Exception){status=e.message?:"导入失败"}finally{busy=false}}}
 val colors=when(theme){1->lightColorScheme(primary=Color(0xFF94658A),background=Color(0xFFFFF5FA));2->darkColorScheme(primary=Color(0xFFE2C38A));else->lightColorScheme(primary=Color(0xFF30343B),background=Color(0xFFF4F5F7))}
 var fontSize by remember{mutableIntStateOf(config.read("font_size","17").toIntOrNull()?.coerceIn(14,24)?:17)};var lineHeight by remember{mutableIntStateOf(config.read("line_height","28").toIntOrNull()?.coerceIn(24,42)?:28)};var letterSpacing by remember{mutableFloatStateOf(config.read("letter_spacing","0.5").toFloatOrNull()?.coerceIn(0f,2f)?:0.5f)};val type=Typography();val reading=type.bodyLarge.copy(fontFamily=FontFamily.SansSerif,fontWeight=FontWeight.Normal,fontSize=fontSize.sp,lineHeight=maxOf(lineHeight,fontSize+4).sp,letterSpacing=letterSpacing.sp)
 MaterialTheme(colorScheme=colors,typography=type.copy(bodyLarge=reading,bodyMedium=reading.copy(fontSize=15.sp,lineHeight=24.sp),headlineMedium=type.headlineMedium.copy(fontWeight=FontWeight.Medium))){Scaffold(bottomBar={if(tab!=0||world==null)NavigationBar{listOf("剧情","世界","好友","我").forEachIndexed{i,s->NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Text(listOf("◇","▤","○","⚙")[i])},label={Text(s)})}}}){pad->Column(Modifier.padding(pad).padding(16.dp).fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
 if(tab!=0)Text(listOf("剧情","世界","好友","我")[tab],style=MaterialTheme.typography.headlineMedium)
 when(tab){
 1->{Button(enabled=!busy,onClick={importer.launch(arrayOf("*/*"))}){Text("导入 Suzu v3 世界包")};OutlinedTextField(name,{name=it},label={Text("世界名称")});Button(onClick={scope.launch{val w=World(UUID.randomUUID().toString(),name,"");store.addWorld(w);world=w;selectedWorldId=w.id;name=""}},enabled=name.isNotBlank()){Text("创建世界")};LazyColumn{items(worlds){w->Card(onClick={world=w;selectedWorldId=w.id;tab=0},modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Text(w.name,Modifier.padding(20.dp))}}}}
 2->{val w=world;if(w==null)Text("请先选择世界") else {FriendPanel(w,store,base,key,friendModel.ifBlank{model})}}
 3->{var appearance by remember{mutableStateOf(false)};TextButton(onClick={appearance=!appearance}){Text("阅读字体设置")};if(appearance){Text("字号 "+fontSize+" sp");Slider(value=fontSize.toFloat(),onValueChange={fontSize=it.toInt()},valueRange=14f..24f,steps=9,onValueChangeFinished={config.saveReading(fontSize,lineHeight,letterSpacing)});Text("行距 "+lineHeight+" sp");Slider(value=lineHeight.toFloat(),onValueChange={lineHeight=it.toInt()},valueRange=24f..42f,steps=17,onValueChangeFinished={config.saveReading(fontSize,lineHeight,letterSpacing)});Text("字间距");Slider(value=letterSpacing,onValueChange={letterSpacing=it},valueRange=0f..2f,onValueChangeFinished={config.saveReading(fontSize,lineHeight,letterSpacing)});Text("阅读效果预览：夜色渐深，远处的灯光依然亮着。",style=reading)}else{Row{listOf("极简","轻小说","电影").forEachIndexed{i,s->TextButton(onClick={theme=i}){Text(s)}}};OutlinedTextField(base,{base=it},label={Text("API 地址（含 /v1）")});OutlinedTextField(key,{key=it},label={Text("API Key（本地加密保存）")},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation());OutlinedTextField(model,{model=it},label={Text("默认模型")});OutlinedTextField(friendModel,{friendModel=it},label={Text("私聊模型（留空使用默认）")});OutlinedTextField(stateModel,{stateModel=it},label={Text("状态分析模型（留空使用默认）")});Button(enabled=!busy,onClick={scope.launch{busy=true;try{models=Api(base,key).models();status="获取 "+models.size+" 个模型"}catch(e:Exception){status=e.message?:"请求失败"}finally{busy=false}}}){Text("获取模型")};Button(onClick={try{config.save(base,key,model);config.saveTaskModels(friendModel,stateModel);status="配置已保存"}catch(e:Exception){status="配置保存失败"}}){Text("保存配置")};LazyColumn{items(models){m->TextButton(onClick={model=m}){Text(m)}}}}}
 0->{val w=world;if(w==null)Text("请先选择世界") else {Row(verticalAlignment=Alignment.CenterVertically){TextButton(enabled=!busy,onClick={tab=1}){Text("‹ 返回")};Text(w.name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)};val cast by remember(w.id){store.characters(w.id)}.collectAsState(initial=emptyList());val turns by remember(w.id){store.turns(w.id)}.collectAsState(initial=emptyList());val head by remember(w.id){store.observeHead(w.id)}.collectAsState(initial=null);val path=branchPath(turns,head?.turnId,{it.id},{it.parent});val chapters=remember(w.id){loadChapterIndex(context,w.id)};var chapterOpen by remember(w.id){mutableStateOf(false)};var chapterQuery by remember(w.id){mutableStateOf("")};var targetChapter by remember(w.id){mutableStateOf<SourceChapter?>(null)};var showBranches by remember(w.id){mutableStateOf(false)};var searchOpen by remember(w.id){mutableStateOf(false)};var query by remember(w.id){mutableStateOf("")};var onlyMarked by remember(w.id){mutableStateOf(false)};var marked by remember(w.id){mutableStateOf(config.bookmarks(w.id))};var editTarget by remember(w.id){mutableStateOf<Turn?>(null)};var editText by remember(w.id){mutableStateOf("")};Row{TextButton(enabled=!busy,onClick={chapterOpen=true}){Text("原著")};TextButton(onClick={showBranches=!showBranches}){Text("时间线 · "+turns.size)};TextButton(onClick={searchOpen=!searchOpen}){Text("搜索")};TextButton(onClick={onlyMarked=!onlyMarked}){Text(if(onlyMarked)"全部" else "书签")}};if(searchOpen)OutlinedTextField(query,{query=it},label={Text("搜索历史剧情")},modifier=Modifier.fillMaxWidth(),singleLine=true);if(chapterOpen)AlertDialog(onDismissRequest={chapterOpen=false},title={Text("原著章节目录")},text={Column{OutlinedTextField(chapterQuery,{chapterQuery=it},label={Text("搜索章节")});if(chapters.isEmpty())Text("世界包未提供可识别的章节索引");LazyColumn(Modifier.heightIn(max=360.dp)){items(chapters.filter{it.title.contains(chapterQuery,true)||it.volume.contains(chapterQuery,true)}){chapter->Column(Modifier.padding(vertical=6.dp)){Text(chapter.volume,style=MaterialTheme.typography.labelMedium);Text(chapter.title);Text(chapter.file.name,style=MaterialTheme.typography.labelSmall);TextButton(enabled=!busy&&model.isNotBlank(),onClick={targetChapter=chapter;chapterOpen=false}){Text("穿梭至此章开头")}}}}}},confirmButton={TextButton(onClick={chapterOpen=false}){Text("关闭")}});targetChapter?.let{chapter->AlertDialog(onDismissRequest={targetChapter=null},title={Text("穿梭至 "+chapter.title)},text={Text("保留玩家状态，原著NPC及世界状态重新初始化，旧分支保留。")},confirmButton={TextButton(enabled=!busy,onClick={targetChapter=null;busy=true;scope.launch{try{val parent=store.head(w.id)?.turnId;val previous=parent?.let{store.snapshot(w.id,it)};require(parent==null||previous!=null){"旧节点缺少完整玩家快照，无法安全穿梭"};val source=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){require(chapter.file.length()<=512*1024){"章节文件过大"};chapter.file.readText()};val messages=JSONArray().put(JSONObject().put("role","system").put("content","依据原著文本推断章节开头的NPC与世界状态，不使用未来剧情，不编造未知事实。返回纯JSON，包含 npc、world 对象及 opening 字符串。")).put(JSONObject().put("role","user").put("content",source));val raw=Api(base,key).chat(model,messages).trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim();val state=JSONObject(raw);val root=Turn(UUID.randomUUID().toString(),w.id,null,"",state.getString("opening"),System.currentTimeMillis());store.jumpToSource(parent,root,StateSnapshot(w.id,root.id,previous?.playerJson?:"{}",state.getJSONObject("npc").toString(),state.getJSONObject("world").toString(),chapter.volume+"/"+chapter.title));searchOpen=false;onlyMarked=false;status=""}catch(e:Exception){status=e.message?:"穿梭失败"}finally{busy=false}}}){Text("创建新分支")}},dismissButton={TextButton(onClick={targetChapter=null}){Text("取消")}})};val visible=if(onlyMarked||searchOpen&&query.isNotBlank())turns.filter{(!onlyMarked||it.id in marked)&&(!searchOpen||query.isBlank()||it.player.contains(query,true)||it.reply.contains(query,true))}else path;if(showBranches){Row(Modifier.horizontalScroll(rememberScrollState())){TextButton(enabled=!busy,onClick={scope.launch{store.checkout(w.id,null)}}){Text("起点")};turns.forEach{t->TextButton(enabled=!busy,onClick={scope.launch{store.checkout(w.id,t.id)}}){Text(t.player.take(12).ifBlank{"继续"})}}}};val listState=rememberLazyListState();LaunchedEffect(w.id,head?.turnId,visible.size,preview){if(!onlyMarked&&!searchOpen){if(preview.isNotEmpty())listState.scrollToItem(visible.size) else if(visible.isNotEmpty())listState.scrollToItem(visible.lastIndex)}};LazyColumn(Modifier.weight(1f),state=listState){items(visible,key={it.id}){t->Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){if(t.player.isNotBlank())Text("你 · "+t.player,Modifier.align(Alignment.End));Row(verticalAlignment=Alignment.CenterVertically){Text("旁白",Modifier.weight(1f),color=Color(0xFF81899B));TextButton(onClick={try{val next=if(t.id in marked)marked-t.id else marked+t.id;config.saveBookmarks(w.id,next);marked=next}catch(e:Exception){status="书签保存失败"}}){Text(if(t.id in marked)"★" else "☆")};TextButton(enabled=!busy,onClick={editTarget=t;editText=t.player}){Text("编辑")};if(t.id !in path.map{it.id})TextButton(enabled=!busy,onClick={scope.launch{store.checkout(w.id,t.id);onlyMarked=false;searchOpen=false}}){Text("定位")}};Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){t.reply.lines().filter{it.isNotBlank()}.forEach{line->val speaker=cast.firstOrNull{c->line.startsWith(c.name+"：")||line.startsWith(c.name+":")};if(speaker!=null){Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(8.dp)){CharacterAvatar(speaker);Column(Modifier.weight(1f)){Text(speaker.name,style=MaterialTheme.typography.labelMedium);Text(line.drop(speaker.name.length+1).trim(),style=reading)}}}else Text(line,style=reading,color=if(line.trimStart().startsWith("“")||line.trimStart().startsWith("\""))MaterialTheme.colorScheme.onSurface else Color(0xFF737D90))}}}}};if(preview.isNotEmpty())item(key="stream-preview"){Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Text(preview,Modifier.padding(16.dp),style=reading)}}};editTarget?.let{target->AlertDialog(onDismissRequest={editTarget=null},title={Text("从此节点重新生成")},text={Column{Text("原剧情保留，确认后从上一节点开始新分支。");OutlinedTextField(editText,{editText=it},label={Text("玩家输入")})}},confirmButton={TextButton(enabled=!busy,onClick={scope.launch{try{store.checkout(w.id,target.parent);input=editText;onlyMarked=false;searchOpen=false;editTarget=null;status="已回到上一节点，发送后创建新分支"}catch(e:Exception){status="切换失败"}}}){Text("确认")}},dismissButton={TextButton(onClick={editTarget=null}){Text("取消")}})};Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(input,{input=it},placeholder={Text("写下你的行动或对话…")},shape=RoundedCornerShape(28.dp),maxLines=5,modifier=Modifier.weight(1f));Button(enabled=generation!=null||(!busy&&model.isNotBlank()),onClick={if(generation!=null){generation?.cancel()}else{val sent=input;busy=true;preview="";generation=scope.launch{try{val parent=store.head(w.id)?.turnId;val history=mutableListOf<Turn>();var cursor=parent;while(cursor!=null&&history.size<20){val t=store.turn(w.id,cursor)?:break;history.add(t);cursor=t.parent};val personas=store.characters(w.id).first().joinToString("\n\n"){c->c.name+"\n"+c.persona};val msgs=JSONArray().put(JSONObject().put("role","system").put("content","你是小说世界旁白与NPC。保持人物设定和因果，不替玩家行动。每位角色的台词独立一行，使用角色姓名：台词格式，旁白另起一行。\n"+w.setting+"\n角色设定：\n"+personas));history.reversed().forEach{t->msgs.put(JSONObject().put("role","user").put("content",t.player));msgs.put(JSONObject().put("role","assistant").put("content",t.reply))};msgs.put(JSONObject().put("role","user").put("content",sent.ifBlank{"继续剧情"}));val previous=parent?.let{store.snapshot(w.id,it)};if(previous!=null){val system=msgs.getJSONObject(0);system.put("content",system.getString("content")+"\n当前玩家状态："+previous.playerJson+"\n当前NPC状态："+previous.npcJson+"\n当前世界状态："+previous.worldJson)};val reply=Api(base,key).stream(model,msgs){delta->preview+=delta};coroutineContext.ensureActive();val statePrompt=JSONArray().put(JSONObject().put("role","system").put("content","提取本轮结束时的完整状态，返回纯JSON对象，包含 player、npc、world 三个对象。保留已有事实，只有剧情明确改变才更新，不编造未知属性。npc以角色姓名为键，只有明确互相同意添加好友或交换联系方式时才设置friend=true，普通相遇不是好友。")).put(JSONObject().put("role","user").put("content",JSONObject().put("previousPlayer",JSONObject(previous?.playerJson?:"{}")).put("previousNpc",JSONObject(previous?.npcJson?:"{}")).put("previousWorld",JSONObject(previous?.worldJson?:"{}")).put("action",sent).put("reply",reply).toString()));val raw=Api(base,key).chat(stateModel.ifBlank{model},statePrompt).trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim();val state=JSONObject(raw);val turn=Turn(UUID.randomUUID().toString(),w.id,parent,sent,reply,System.currentTimeMillis());coroutineContext.ensureActive();store.commitSnapshot(turn,StateSnapshot(w.id,turn.id,state.getJSONObject("player").toString(),state.getJSONObject("npc").toString(),state.getJSONObject("world").toString(),previous?.sourceChapter));if(input==sent)input="";status=""}catch(e:CancellationException){status="已停止生成"}catch(e:Exception){status=e.message?:"请求失败"}finally{busy=false;preview="";generation=null}}}}){Text(if(generation!=null)"■" else "↑")}}}}
 };if(status.isNotBlank())Text(status,color=MaterialTheme.colorScheme.error)
 }}}}

@Composable private fun CharacterAvatar(character:Character){
 val bitmap=remember(character.avatar){runCatching{if(character.avatar.isBlank())null else {val options=BitmapFactory.Options().apply{inSampleSize=4};BitmapFactory.decodeFile(character.avatar,options)?.asImageBitmap()}}.getOrNull()}
 if(bitmap!=null)Image(bitmap,contentDescription=character.name,modifier=Modifier.size(36.dp).clip(CircleShape),contentScale=ContentScale.Crop)
 else Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){Text(character.name.take(1))}
}

private data class SourceChapter(val volume:String,val title:String,val file:java.io.File)
private fun loadChapterIndex(context:Context,worldId:String):List<SourceChapter>{
 val root=java.io.File(context.filesDir,"worlds/"+worldId)
 if(!root.isDirectory)return emptyList()
 return runCatching{
  val manifest=JSONObject(java.io.File(root,"manifest.json").readText())
  val array=manifest.optJSONArray("chapters")?:manifest.optJSONObject("world")?.optJSONArray("chapters")?:return emptyList()
  (0 until array.length()).mapNotNull{i->
   val c=array.optJSONObject(i)?:return@mapNotNull null
   val title=c.optString("title").ifBlank{c.optString("name")}
   val path=c.optString("path").ifBlank{c.optString("file")}
   if(title.isBlank()||path.isBlank())return@mapNotNull null
   val file=java.io.File(root,path).canonicalFile
   if(!file.path.startsWith(root.canonicalPath+java.io.File.separator)||!file.isFile)return@mapNotNull null
   SourceChapter(c.optString("volume"),title,file)
  }
 }.getOrDefault(emptyList())
}

@Composable private fun ColumnScope.FriendPanel(world:World,store:Store,base:String,key:String,model:String){
 val context=LocalContext.current
 val prefs=remember(context){context.getSharedPreferences("friend_history",Context.MODE_PRIVATE)}
 val head by remember(world.id){store.observeHead(world.id)}.collectAsState(initial=null)
 val turns by remember(world.id){store.turns(world.id)}.collectAsState(initial=emptyList())
 val cast by remember(world.id){store.characters(world.id)}.collectAsState(initial=emptyList())
 val path=branchPath(turns,head?.turnId,{it.id},{it.parent})
 val node=head?.turnId
 val scope=rememberCoroutineScope()
 var selected by remember(world.id,node){mutableStateOf<Character?>(null)}
 var draft by remember(world.id,node){mutableStateOf("")}
 var busy by remember(world.id,node){mutableStateOf(false)}
 var error by remember(world.id,node){mutableStateOf("")}
 var state by remember(world.id,node){mutableStateOf<JSONObject?>(null)}
 LaunchedEffect(world.id,node){state=node?.let{store.snapshot(world.id,it)}?.let{runCatching{JSONObject(it.npcJson)}.getOrNull()}}
 val known=cast.filter{c->val n=state?.optJSONObject(c.id)?:state?.optJSONObject(c.name);n?.optBoolean("friend",false)==true}
 val character=selected
 if(character==null){
  if(known.isEmpty())Text("暂无好友。请在剧情中与角色建立联系。")
  LazyColumn{items(known){c->Card(onClick={selected=c},modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){CharacterAvatar(c);Text(c.name,Modifier.padding(start=12.dp))}}}}
 }else{
  val storageKey="chat:"+world.id+":"+node+":"+character.id
  var messages by remember(storageKey,path){mutableStateOf(runCatching{val inherited=path.asReversed().firstNotNullOfOrNull{t->prefs.getString("chat:"+world.id+":"+t.id+":"+character.id,null)};JSONArray(inherited?:prefs.getString(storageKey,"[]"))}.getOrDefault(JSONArray()))}
  Row(verticalAlignment=Alignment.CenterVertically){TextButton(enabled=!busy,onClick={selected=null}){Text("返回")};CharacterAvatar(character);Text(character.name)}
  LazyColumn(Modifier.weight(1f)){items(messages.length()){i->val m=messages.getJSONObject(i);Text((if(m.optString("role")=="user")"你：" else character.name+"：")+m.optString("content"),Modifier.padding(8.dp))}}
  Row(verticalAlignment=Alignment.CenterVertically){OutlinedTextField(draft,{draft=it},modifier=Modifier.weight(1f),placeholder={Text("发送私信")});Button(enabled=!busy&&draft.isNotBlank()&&model.isNotBlank(),onClick={val sent=draft;busy=true;scope.launch{try{
   val req=JSONArray().put(JSONObject().put("role","system").put("content","你是"+character.name+"。以角色身份私聊，不替玩家行动。仅依据已知剧情和当前关系，不泄露未来。"+character.persona+"\\n当前关系："+(state?.optJSONObject(character.id)?:state?.optJSONObject(character.name))+"\\n近期剧情："+path.takeLast(6).joinToString("\\n"){it.player+"\\n"+it.reply}))
   for(i in 0 until messages.length())req.put(messages.getJSONObject(i))
   val user=JSONObject().put("role","user").put("content",sent);req.put(user)
   val reply=Api(base,key).chat(model,req)
   check(store.head(world.id)?.turnId==node){"时间线已改变"}
   val updated=JSONArray(messages.toString()).put(user).put(JSONObject().put("role","assistant").put("content",reply))
   check(prefs.edit().putString(storageKey,updated.toString()).commit()){"私聊保存失败"}
   messages=updated;if(draft==sent)draft="";error=""
  }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"私聊失败"}finally{busy=false}}}){Text("发送")}}
 }
 if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
}
