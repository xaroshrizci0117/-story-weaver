package com.storyweaver.app
import android.os.Bundle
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.room.Room
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.json.*
import java.util.UUID
class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val db=Room.databaseBuilder(applicationContext,WeaverDb::class.java,"weaver.db").build();setContent{Weaver(db.store())}}
}
@Composable fun Weaver(store:Store){
 var tab by remember{mutableIntStateOf(1)};var theme by remember{mutableIntStateOf(0)};val scope=rememberCoroutineScope();val worlds by store.worlds().collectAsState(initial=emptyList());var world by remember{mutableStateOf<World?>(null)};var name by remember{mutableStateOf("")};var input by remember{mutableStateOf("")};var base by remember{mutableStateOf("https://api.openai.com/v1")};var key by remember{mutableStateOf("")};var model by remember{mutableStateOf("")};var models by remember{mutableStateOf(emptyList<String>())};var status by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)}
 val context=LocalContext.current
 val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)scope.launch{busy=true;try{world=importPackage(context,uri,store);status="导入成功";tab=0}catch(e:Exception){status=e.message?:"导入失败"}finally{busy=false}}}
 val colors=when(theme){1->lightColorScheme(primary=Color(0xFF94658A),background=Color(0xFFFFF5FA));2->darkColorScheme(primary=Color(0xFFE2C38A));else->lightColorScheme(primary=Color(0xFF30343B),background=Color(0xFFF4F5F7))}
 MaterialTheme(colorScheme=colors){Scaffold(bottomBar={NavigationBar{listOf("对话","世界","角色","我").forEachIndexed{i,s->NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Text(listOf("◇","▤","○","⚙")[i])},label={Text(s)})}}}){pad->Column(Modifier.padding(pad).padding(16.dp).fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
 Text("织界 · "+listOf("对话","世界","角色","设置")[tab],style=MaterialTheme.typography.headlineMedium)
 when(tab){
 1->{Button(enabled=!busy,onClick={importer.launch(arrayOf("*/*"))}){Text("导入 Suzu v3 世界包")};OutlinedTextField(name,{name=it},label={Text("世界名称")});Button(onClick={scope.launch{val w=World(UUID.randomUUID().toString(),name,"");store.addWorld(w);world=w;name=""}},enabled=name.isNotBlank()){Text("创建世界")};LazyColumn{items(worlds){w->Card(onClick={world=w;tab=0},modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)){Text(w.name,Modifier.padding(20.dp))}}}}
 2->{val w=world;if(w==null)Text("请先选择世界") else {val chars by remember(w.id){store.characters(w.id)}.collectAsState(initial=emptyList());LazyColumn{items(chars){c->Text(c.name,Modifier.padding(12.dp))}}}}
 3->{Row{listOf("极简","轻小说","电影").forEachIndexed{i,s->TextButton(onClick={theme=i}){Text(s)}}};OutlinedTextField(base,{base=it},label={Text("API 地址（含 /v1）")});OutlinedTextField(key,{key=it},label={Text("API Key（仅本次运行）")},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation());OutlinedTextField(model,{model=it},label={Text("模型")});Button(enabled=!busy,onClick={scope.launch{busy=true;try{models=Api(base,key).models();status="获取 "+models.size+" 个模型"}catch(e:Exception){status=e.message?:"请求失败"}finally{busy=false}}}){Text("获取模型")};LazyColumn{items(models){m->TextButton(onClick={model=m}){Text(m)}}}}
 0->{val w=world;if(w==null)Text("请先选择世界") else {Text(w.name);val turns by remember(w.id){store.turns(w.id)}.collectAsState(initial=emptyList());val head by remember(w.id){store.observeHead(w.id)}.collectAsState(initial=null);val path=branchPath(turns,head?.turnId,{it.id},{it.parent});var showBranches by remember(w.id){mutableStateOf(false)};TextButton(onClick={showBranches=!showBranches}){Text("时间线 · "+turns.size+" 个节点")};if(showBranches){Row(Modifier.horizontalScroll(rememberScrollState())){TextButton(enabled=!busy,onClick={scope.launch{store.checkout(w.id,null)}}){Text("起点")};turns.forEach{t->TextButton(enabled=!busy,onClick={scope.launch{store.checkout(w.id,t.id)}}){Text(t.player.take(12).ifBlank{"继续"})}}}};LazyColumn(Modifier.weight(1f)){items(path){t->Card(Modifier.fillMaxWidth().padding(4.dp)){Column(Modifier.padding(12.dp)){Text("你 · "+t.player);Text(t.reply)}}}};OutlinedTextField(input,{input=it},label={Text("说话或行动")});Button(enabled=!busy&&model.isNotBlank(),onClick={val sent=input;scope.launch{busy=true;try{val parent=store.head(w.id)?.turnId;val history=mutableListOf<Turn>();var cursor=parent;while(cursor!=null&&history.size<20){val t=store.turn(w.id,cursor)?:break;history.add(t);cursor=t.parent};val personas=store.characters(w.id).first().joinToString("\n\n"){c->c.name+"\n"+c.persona};val msgs=JSONArray().put(JSONObject().put("role","system").put("content","你是小说世界旁白与NPC。保持人物设定和因果，不替玩家行动。\n"+w.setting+"\n角色设定：\n"+personas));history.reversed().forEach{t->msgs.put(JSONObject().put("role","user").put("content",t.player));msgs.put(JSONObject().put("role","assistant").put("content",t.reply))};msgs.put(JSONObject().put("role","user").put("content",sent.ifBlank{"继续剧情"}));val reply=Api(base,key).chat(model,msgs);store.commit(Turn(UUID.randomUUID().toString(),w.id,parent,sent,reply,System.currentTimeMillis()));if(input==sent)input="";status=""}catch(e:Exception){status=e.message?:"请求失败"}finally{busy=false}}}){Text(if(busy)"生成中" else "发送 / 继续")}}}
 };if(status.isNotBlank())Text(status,color=MaterialTheme.colorScheme.error)
 }}}}
