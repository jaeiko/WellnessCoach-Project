package com.samsung.health.mysteps.presentation.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.samsung.health.mysteps.BuildConfig

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LiveCallDialog(ticket: suspend () -> String, turn: (String,String,Boolean)->Unit, end: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val page=BuildConfig.WELLNESS_API_URL+"live-call/index.html"
    val site=Uri.parse(page)
    val currentTicket by rememberUpdatedState(ticket)
    val currentTurn by rememberUpdatedState(turn)
    val currentEnd by rememberUpdatedState(end)
    var error by remember { mutableStateOf("") }
    val web=remember { WebView(context) }
    var closed by remember { mutableStateOf(false) }
    fun trusted(url: Uri)=site.scheme=="https" && url.scheme==site.scheme && url.host==site.host && url.port==site.port
    DisposableEffect(web) {
        web.settings.apply { javaScriptEnabled=true;allowFileAccess=false;allowContentAccess=false
            mediaPlaybackRequiresUserGesture=false;cacheMode=WebSettings.LOAD_NO_CACHE }
        web.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view: WebView,req: WebResourceRequest):Boolean = !req.isForMainFrame || req.url.toString()!=page
            override fun onReceivedError(view:WebView,req:WebResourceRequest,err:WebResourceError){if(req.isForMainFrame)error="통화 화면을 열지 못했어요."}
            override fun onReceivedHttpError(view:WebView,req:WebResourceRequest,res:WebResourceResponse){if(req.isForMainFrame)error="지금 통화 서버를 열 수 없어요."}
        }
        web.webChromeClient=object:WebChromeClient(){
            override fun onPermissionRequest(req: PermissionRequest) {
                if(!closed && trusted(req.origin) && web.url==page && ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED && PermissionRequest.RESOURCE_AUDIO_CAPTURE in req.resources)
                    req.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else req.deny()
            }
        }
        web.addJavascriptInterface(object {
            @JavascriptInterface fun post(raw:String){
                if(raw.length>20000)return
                web.post ui@ {
                    if(closed || web.url!=page)return@ui
                    val ev=runCatching {JSONObject(raw)}.getOrNull()?:return@ui
                    when(ev.optString("type")){
                        "ticket"->scope.launch {
                            val reply=try { JSONObject(currentTicket()) } catch(e:CancellationException){throw e}
                                catch(_:Exception){JSONObject().put("error","통화 서버에 연결하지 못했어요. 다시 시도해 주세요.")}
                            if(!closed && web.url==page)web.evaluateJavascript("window.receiveTicket("+reply.toString()+")",null)
                        }
                        "turn"->currentTurn(ev.optString("user"),ev.optString("coach"),ev.optBoolean("interrupted"))
                        "end"->currentEnd()
                    }
                }
            }
        },"WelcoLive")
        if(site.scheme=="https")web.loadUrl(page) else error="실시간 통화는 운영 버전에서 사용할 수 있어요."
        onDispose{closed=true;web.removeJavascriptInterface("WelcoLive");web.stopLoading();web.loadUrl("about:blank");web.destroy()}
    }
    Dialog(onDismissRequest=end) {
        Surface(shape=MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(8.dp)){
                if(error.isNotBlank())Text(error,Modifier.padding(12.dp))
                else AndroidView(factory={web},modifier=Modifier.fillMaxWidth().height(300.dp))
                TextButton(onClick={if(web.url==page&&error.isBlank())web.evaluateJavascript("window.endWelcoLive?.()",null) else end()}){Text("닫기")}
            }
        }
    }
}
