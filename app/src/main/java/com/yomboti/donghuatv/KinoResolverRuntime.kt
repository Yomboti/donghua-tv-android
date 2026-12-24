package com.yomboti.donghuatv
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.spec.PBEKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

data class KinoResolvedStream(val url:String,val kind:String,val server:String,val referer:String,val headers:Map<String,String>)
data class KinoResolveResult(val streams:List<KinoResolvedStream>,val error:String?)

/** Runs the upstream Kino Resolver JavaScript bundle with native HTTP and crypto bridges. */
class KinoResolverRuntime(context:Context) {
 private val main=Handler(Looper.getMainLooper())
 private val ready=CompletableDeferred<Unit>()
 private val seq=AtomicInteger(1)
 private val pending=ConcurrentHashMap<Int,Continuation<JSONObject>>()
 private val bridge=Bridge()
 private var started=false
 @SuppressLint("SetJavaScriptEnabled")
 val webView:WebView=WebView(context).apply {
  setBackgroundColor(Color.TRANSPARENT);alpha=0f;isFocusable=false;isFocusableInTouchMode=false
  settings.javaScriptEnabled=true;settings.domStorageEnabled=true;settings.allowFileAccess=true
  webChromeClient=WebChromeClient();addJavascriptInterface(bridge,"NativeBridge")
  webViewClient=object:WebViewClient(){override fun onPageFinished(v:WebView?,u:String?){if(!ready.isCompleted)ready.complete(Unit);Diag.log("KINO_ENGINE ready")}}
 }
 fun start(){if(started)return;started=true;webView.loadUrl("file:///android_asset/kino_resolver.html")}
 suspend fun resolve(url:String,referer:String):KinoResolveResult {
  start();withTimeout(20000){ready.await()}
  val id=seq.getAndIncrement()
  val result=withTimeout(28000){
   kotlinx.coroutines.suspendCancellableCoroutine<JSONObject>{c->
    pending[id]=c;c.invokeOnCancellation{pending.remove(id)}
    val js="(async function(){try{const r=await window.__kinoResolverResolve({url:"+JSONObject.quote(url)+",referer:"+JSONObject.quote(referer)+"});NativeBridge.onResolverResult("+id+",JSON.stringify(r||{}));}catch(e){NativeBridge.onResolverResult("+id+",JSON.stringify({streams:[],error:'runtime_error',message:String(e&&e.message||e)}));}})();"
    main.post{try{webView.evaluateJavascript(js,null)}catch(e:Throwable){pending.remove(id);if(c.isActive)c.resumeWithException(e)}}
   }
  }
  val out=mutableListOf<KinoResolvedStream>();val a=result.optJSONArray("streams")?:JSONArray()
  for(i in 0 until a.length()){
   val o=a.optJSONObject(i)?:continue;val u=o.optString("url","");if(!u.startsWith("http",true))continue
   val kind=o.optString("kind","mp4");if(kind=="bytes"){Diag.log("KINO_ENGINE bytes omitido: necesita byte-source");continue}
   val h=linkedMapOf<String,String>();val hs=o.optJSONArray("headers")
   if(hs!=null)for(j in 0 until hs.length()){val x=hs.optJSONObject(j)?:continue;val k=x.optString("name","");if(k.isNotBlank())h[k]=x.optString("value","")}
   val ho=o.optJSONObject("headers");if(ho!=null){val it=ho.keys();while(it.hasNext()){val k=it.next();h[k]=ho.optString(k,"")}}
   val ref=o.optString("referer",referer);if(ref.isNotBlank()&&h.keys.none{it.equals("Referer",true)})h["Referer"]=ref
   out+=KinoResolvedStream(u,kind,o.optString("server","Kino Resolver"),ref,h)
  }
  return KinoResolveResult(out,result.optString("error").takeIf{it.isNotBlank()&&it!="null"})
 }
 fun close(){pending.values.forEach{if(it.isActive)it.resumeWithException(IllegalStateException("resolver closed"))};pending.clear();main.post{webView.stopLoading();webView.destroy()}}
 private fun done(id:Int,s:String){val c=pending.remove(id)?:return;val j=runCatching{JSONObject(s)}.getOrElse{JSONObject().put("streams",JSONArray()).put("error","invalid_result")};main.post{if(c.isActive)c.resume(j)}}
 inner class Bridge {
  @android.webkit.JavascriptInterface fun onResolverResult(id:Int,payload:String)=done(id,payload)
  @android.webkit.JavascriptInterface fun fetchSync(url:String,opts:String):String=runCatching{fetch(url,JSONObject(opts))}.getOrElse{JSONObject().put("status",0).put("ok",false).put("headers",JSONObject()).put("body","").put("error",it.message).toString()}
  @android.webkit.JavascriptInterface fun cryptoSync(op:String,alg:String,p:String):String=crypto(op,alg,JSONObject(p))
  @android.webkit.JavascriptInterface fun cookieGet(url:String,name:String):String{val all=runCatching{CookieManager.getInstance().getCookie(url)}.getOrNull().orEmpty();return all.split(";").firstOrNull{it.trim().substringBefore("=").trim()==name}?.substringAfter("=","")?.trim().orEmpty()}
  @android.webkit.JavascriptInterface fun log(s:String){Diag.log("KINO "+s)}
 }
 private fun fetch(url:String,o:JSONObject):String {
  val c=URL(url).openConnection() as HttpURLConnection;val t=o.optInt("timeoutMs",18000).coerceIn(1000,30000)
  c.connectTimeout=t;c.readTimeout=t;c.instanceFollowRedirects=o.optString("redirect","follow")!="manual"
  val method=o.optString("method","GET").uppercase();c.requestMethod=method;c.setRequestProperty("Accept-Encoding","identity")
  val h=o.optJSONObject("headers")?:JSONObject();val it=h.keys();while(it.hasNext()){val k=it.next();val v=h.opt(k);if(v!=null&&v!=JSONObject.NULL)c.setRequestProperty(k,v.toString())}
  val ck=runCatching{CookieManager.getInstance().getCookie(url)}.getOrNull();if(!ck.isNullOrBlank()&&!h.has("Cookie"))c.setRequestProperty("Cookie",ck)
  val body=o.opt("body");if(body!=null&&body!=JSONObject.NULL&&method!="GET"&&method!="HEAD"){
   val text=if(body is JSONObject&&body.has("form")){val f=body.getJSONObject("form");f.keys().asSequence().map{k->URLEncoder.encode(k,"UTF-8")+"="+URLEncoder.encode(f.optString(k),"UTF-8")}.joinToString("&").also{if(!h.has("Content-Type"))c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")}}else body.toString()
   c.doOutput=true;c.outputStream.use{it.write(text.toByteArray(Charsets.UTF_8))}
  }
  return try{
   val status=c.responseCode;val headers=JSONObject()
   c.headerFields.forEach{(k,vs)->if(k!=null&&!vs.isNullOrEmpty()){headers.put(k.lowercase(),vs.joinToString(", "));if(k.equals("set-cookie",true))vs.forEach{runCatching{CookieManager.getInstance().setCookie(url,it)}}}}
   val input=if(status in 200..399)c.inputStream else c.errorStream;val bytes=ByteArrayOutputStream()
   input?.use{stream->val b=ByteArray(8192);var total=0;while(true){val n=stream.read(b);if(n<0||total>=4*1024*1024)break;val take=minOf(n,4*1024*1024-total);bytes.write(b,0,take);total+=take}}
   JSONObject().put("status",status).put("ok",status in 200..299).put("headers",headers).put("body",bytes.toString("UTF-8")).put("url",c.url.toString()).toString()
  }finally{c.disconnect()}
 }
 private fun crypto(op:String,alg:String,p:JSONObject):String{
  if(op=="hash"){val b=decode(p.optString("data"),p.optString("inputEncoding","utf8"));val n=when(alg.lowercase()){"md5"->"MD5";"sha1"->"SHA-1";"sha256"->"SHA-256";"sha384"->"SHA-384";"sha512"->"SHA-512";else->error("hash unsupported")};return encode(MessageDigest.getInstance(n).digest(b),p.optString("outputEncoding","hex"))}
  if(op=="pbkdf2"){val n=when(alg.lowercase()){"sha256"->"PBKDF2WithHmacSHA256";"sha384"->"PBKDF2WithHmacSHA384";"sha512"->"PBKDF2WithHmacSHA512";else->error("pbkdf2 unsupported")};val salt=decode(p.optString("salt"),p.optString("saltEncoding","hex"));val spec=PBEKeySpec(p.optString("password").toCharArray(),salt,p.optInt("iterations",1).coerceIn(1,2000000),p.optInt("keyLength",32).coerceIn(1,128)*8);return encode(SecretKeyFactory.getInstance(n).generateSecret(spec).encoded,p.optString("outputEncoding","hex"))}
  val key=decode(p.optString("key"),p.optString("keyEncoding","hex"));val iv=decode(p.optString("iv"),p.optString("ivEncoding","hex"));val data=decode(p.optString("data"),p.optString("inputEncoding","utf8"))
  val tr=when(alg.lowercase()){"aes-128-cbc"->"AES/CBC/PKCS5Padding";"aes-256-ctr"->"AES/CTR/NoPadding";"aes-256-gcm"->"AES/GCM/NoPadding";else->error("cipher unsupported")}
  val c=Cipher.getInstance(tr);val keySpec=SecretKeySpec(key,"AES")
  if(alg.endsWith("-gcm",true))c.init(if(op=="encrypt")Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,keySpec,GCMParameterSpec(128,iv)) else c.init(if(op=="encrypt")Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,keySpec,IvParameterSpec(iv))
  return encode(c.doFinal(data),p.optString("outputEncoding","hex"))
 }
 private fun decode(s:String,e:String):ByteArray=when(e.lowercase()){"hex"->s.chunked(2).filter{it.length==2}.map{it.toInt(16).toByte()}.toByteArray();"base64"->Base64.getDecoder().decode(s);"base64url"->Base64.getUrlDecoder().decode(s);else->s.toByteArray(Charsets.UTF_8)}
 private fun encode(b:ByteArray,e:String):String=when(e.lowercase()){"utf8","utf-8","text"->b.toString(Charsets.UTF_8);"base64"->Base64.getEncoder().encodeToString(b);"base64url"->Base64.getUrlEncoder().withoutPadding().encodeToString(b);else->b.joinToString(""){"%02x".format(it.toInt() and 255)}}
}
