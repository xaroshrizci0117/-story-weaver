package com.storyweaver.app
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream
suspend fun importPackage(context:Context, uri:Uri, store:Store):World = withContext(Dispatchers.IO) {
 val id=UUID.randomUUID().toString()
 val dir=File(context.filesDir,"worlds/$id").apply{mkdirs()}
 try {
  var total=0L
  ZipInputStream(context.contentResolver.openInputStream(uri)?:error("无法读取文件")).use { zip ->
   var count=0
   while(true){val entry=zip.nextEntry?:break;require(++count<=20000){"文件过多"};val out=File(dir,entry.name).canonicalFile
    require(out.path.startsWith(dir.canonicalPath+File.separator)){"非法路径"}
    if(entry.isDirectory)out.mkdirs() else {out.parentFile?.mkdirs();out.outputStream().use{dst->val buf=ByteArray(8192);while(true){val n=zip.read(buf);if(n<0)break;total+=n;require(total<=256L*1024*1024){"解压超出限制"};dst.write(buf,0,n)}}};zip.closeEntry()
   }
  }
  fun file(path:String):File {val f=File(dir,path).canonicalFile;require(f.path.startsWith(dir.canonicalPath+File.separator));return f}
  val m=JSONObject(file("manifest.json").readText());require(m.getString("format")=="suzu-world-package"&&m.getInt("version")==3){"不支持的世界包版本"}
  val w=m.getJSONObject("world");val world=World(id,w.getString("name"),file(w.getString("setting")).readText())
  val a=m.getJSONArray("members");val chars=(0 until a.length()).map{i->val c=a.getJSONObject(i);val k=c.getString("key");val persona=file("members/$k/definition/persona.md");Character(id,k,c.getString("name"),if(persona.exists())persona.readText() else c.optString("title"),c.optString("avatar").takeIf{it.isNotBlank()}?.let{file(it).absolutePath}?:"")}
  store.importWorld(world,chars);world
 }catch(e:Exception){dir.deleteRecursively();throw e}
}