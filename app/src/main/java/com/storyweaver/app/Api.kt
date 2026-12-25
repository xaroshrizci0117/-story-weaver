package com.storyweaver.app
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
class Api(private val base:String,private val key:String){
 private val client=OkHttpClient.Builder().callTimeout(90,java.util.concurrent.TimeUnit.SECONDS).build()
 private fun request(path:String):Request.Builder { val url=base.trimEnd('/')+path; require(url.startsWith("https://")); return Request.Builder().url(url).header("Authorization","Bearer $key") }
 private fun execute(req:Request):JSONObject=client.newCall(req).execute().use{r-> if(!r.isSuccessful) error("HTTP ${r.code}"); JSONObject(r.body?.string()?:error("空响应")) }
 suspend fun models()=withContext(Dispatchers.IO){val a=execute(request("/models").build()).getJSONArray("data"); List(a.length()){a.getJSONObject(it).getString("id")}.sorted()}
 suspend fun chat(model:String,messages:JSONArray)=withContext(Dispatchers.IO){val payload=JSONObject().put("model",model).put("messages",messages).put("stream",false);execute(request("/chat/completions").post(payload.toString().toRequestBody("application/json".toMediaType())).build()).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")}
}