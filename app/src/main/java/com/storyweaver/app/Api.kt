package com.storyweaver.app
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.channels.Channel
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
class Api(private val base:String,private val key:String){
 private val client=OkHttpClient.Builder().callTimeout(90,java.util.concurrent.TimeUnit.SECONDS).build()
 private fun request(path:String):Request.Builder { val url=base.trimEnd('/')+path; require(url.startsWith("https://")); return Request.Builder().url(url).header("Authorization","Bearer $key") }
 private fun execute(req:Request):JSONObject=client.newCall(req).execute().use{r-> if(!r.isSuccessful) error("HTTP ${r.code}"); JSONObject(r.body?.string()?:error("空响应")) }
 suspend fun models()=withContext(Dispatchers.IO){val a=execute(request("/models").build()).getJSONArray("data"); List(a.length()){a.getJSONObject(it).getString("id")}.sorted()}
 suspend fun chat(model:String,messages:JSONArray)=withContext(Dispatchers.IO){val payload=JSONObject().put("model",model).put("messages",messages).put("stream",false);execute(request("/chat/completions").post(payload.toString().toRequestBody("application/json".toMediaType())).build()).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")}

 suspend fun stream(model:String,messages:JSONArray,onDelta:(String)->Unit):String {
  val payload=JSONObject().put("model",model).put("messages",messages).put("stream",true)
  val call=client.newCall(request("/chat/completions").header("Accept","text/event-stream").post(payload.toString().toRequestBody("application/json".toMediaType())).build())
  val events=Channel<String>(Channel.UNLIMITED)
  call.enqueue(object:Callback{
   override fun onFailure(call:Call,e:java.io.IOException){events.close(e)}
   override fun onResponse(call:Call,response:Response){
    try{response.use{r->
     check(r.isSuccessful){"HTTP "+r.code}
     val source=r.body?.source()?:error("空响应")
     var done=false
     while(!source.exhausted()){
      val line=source.readUtf8Line()?:break
      if(!line.startsWith("data:"))continue
      val data=line.removePrefix("data:").trim()
      if(data=="[DONE]"){done=true;break}
      if(data.isEmpty())continue
      val obj=JSONObject(data)
      if(obj.has("error"))error("模型返回错误")
      val choice=obj.optJSONArray("choices")?.optJSONObject(0)?:continue
      val delta=choice.optJSONObject("delta")?.optString("content","").orEmpty()
      if(delta.isNotEmpty())events.trySend(delta)
      if(choice.optString("finish_reason","") in listOf("stop","length","content_filter"))done=true
     }
     check(done){"流式响应意外中断"}
    };events.close()}catch(e:Exception){events.close(e)}
   }
  })
  val result=StringBuilder()
  try{for(delta in events){result.append(delta);onDelta(delta)};check(result.isNotBlank()){"模型未返回正文"};return result.toString()}
  finally{call.cancel();events.cancel()}
 }
}
