"use strict";
const phase=document.getElementById("phase"), caption=document.getElementById("caption"), start=document.getElementById("start");
let socket=null, mic=null, audio=null, capture=null, active=false, ready=false, retried=false, greeted=false;
let seq=0, queued=0, nextPlay=0, timer=0, user="", coach="", chain=Promise.resolve();
const playing=new Set();
function nativeEvent(event){
  if(window.webkit?.messageHandlers?.welcoLive)window.webkit.messageHandlers.welcoLive.postMessage(event);
  else if(window.WelcoLive)window.WelcoLive.post(JSON.stringify(event));
}
function flush(){
  for(const source of playing){try{source.stop();}catch(_){}}
  playing.clear();nextPlay=0;
}
function commit(interrupted=false){
  if(user.trim()||coach.trim())nativeEvent({type:"turn",user:user.trim().slice(0,4000),coach:coach.trim().slice(0,4000),interrupted});
  user="";coach="";
}
function detach(){clearTimeout(timer);ready=false;if(socket){socket.onclose=null;socket.onerror=null;socket.onmessage=null;socket.close();socket=null;}flush();}
function stop(message,close=false){
  ++seq;active=false;detach();commit(true);
  if(capture){capture.disconnect();capture.port.onmessage=null;capture=null;}
  if(mic){mic.getTracks().forEach(t=>t.stop());mic=null;}
  if(audio){audio.close().catch(()=>{});audio=null;}
  start.hidden=false;start.disabled=false;phase.textContent=message;
  if(close)nativeEvent({type:"end"});
}
function ticket(){
  phase.textContent=retried?"통화를 다시 연결하고 있어요.":"웰코에게 연결하고 있어요.";
  timer=setTimeout(()=>stop("연결이 늦어져 마이크를 껐어요. 다시 시작할 수 있어요."),18000);
  nativeEvent({type:"ticket"});
}
function lost(){
  if(!active)return;
  detach();commit(true);
  if(!retried&&!document.hidden){retried=true;++seq;ticket();}
  else stop("연결이 끊겼어요. 앞서 나눈 대화는 채팅에서 볼 수 있어요.");
}
function providerClosed(code, reason){
  // Never display a provider payload or record it in the chat.
  const message=String(reason||"").toLowerCase();
  if(Number(code)===402 || (message.includes("prepay") && message.includes("deplet"))){
    stop("지금은 웰코와 통화할 수 없어요. 마이크를 껐어요. 채팅은 계속할 수 있어요.");
  }else if(message==="provider_permission" || [401,403,1008].includes(Number(code))){
    stop("통화 연결이 거절됐어요. 마이크를 껐어요. 채팅은 계속할 수 있어요.");
  }else lost();
}
function queueAudio(b64){
  const raw=atob(b64),size=Math.floor(raw.length/2);
  if(!size||!audio)return;
  const buf=audio.createBuffer(1,size,24000),out=buf.getChannelData(0);
  for(let i=0;i<size;i++){const n=raw.charCodeAt(2*i)|(raw.charCodeAt(2*i+1)<<8);out[i]=(n>=32768?n-65536:n)/32768;}
  const source=audio.createBufferSource();source.buffer=buf;source.connect(audio.destination);
  const t=Math.max(audio.currentTime+.012,nextPlay);
  nextPlay=t+buf.duration;playing.add(source);source.onended=()=>{playing.delete(source);if(!playing.size&&active&&ready)phase.textContent="듣고 있어요";};source.start(t);
}
function mergeText(old,part){
  if(!part)return old;
  if(part.startsWith(old)&&old.length)return part;
  return (old+part).slice(-4000);
}
window.receiveTicket=function(data){
  if(!active||socket)return;
  const relay=data?.transport==="vertex";
  if(!data?.token||(relay ? typeof data.state!=="string" : !/^models\/[A-Za-z0-9._-]+$/.test(data.model))){stop(data?.error||"통화 서버에 연결하지 못했어요.");return;}
  const id=seq;
  const url=relay ? "wss://"+location.host+"/voice/stream" : "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained?access_token="+encodeURIComponent(data.token);
  const ws=new WebSocket(url);
  socket=ws;
  ws.onopen=()=>ws.send(JSON.stringify(relay ? {ticket:data.token,state:data.state} : {setup:{model:data.model,generationConfig:{responseModalities:["AUDIO"]}}}));
  ws.onmessage=event=>{
    chain=chain.then(async()=>{
      if(id!==seq||ws!==socket)return;
      const msg=JSON.parse(typeof event.data==="string"?event.data:await event.data.text());
      if(id!==seq||ws!==socket)return;
      if(msg.setupComplete){
        clearTimeout(timer);ready=true;phase.textContent="듣고 있어요";
        if(!greeted){
          greeted=true;
          ws.send(JSON.stringify(relay ? {callStart:true} : {clientContent:{turns:[{role:"user",parts:[{text:"새 통화가 연결됐습니다. 지정된 첫 인사만 그대로 말하고 상대의 말을 기다리세요."}]}],turnComplete:true}}));
        }
        return;
      }
      if(msg.error){providerClosed(msg.error.code,msg.error.message);return;}
      const c=msg.serverContent||{};
      if(c.interrupted){flush();commit(true);phase.textContent="듣고 있어요";}
      user=mergeText(user,c.inputTranscription?.text);
      coach=mergeText(coach,c.outputTranscription?.text);
      if(user||coach)caption.textContent=coach||user;
      for(const p of c.modelTurn?.parts||[]){
        if(p.inlineData?.mimeType?.startsWith("audio/pcm")){phase.textContent="웰코가 말하고 있어요";queueAudio(p.inlineData.data);}
      }
      if(c.turnComplete)commit();
      if(msg.goAway)phase.textContent="곧 통화를 다시 연결해요.";
    }).catch(()=>{if(id===seq)lost();});
  };
  ws.onclose=event=>{if(id===seq)providerClosed(event.code,event.reason);};
  // Browsers deliver a close event after an error; it carries the reason needed to decide whether to reconnect.
};
start.onclick=async()=>{
  if(active)return;
  active=true;retried=false;greeted=false;const id=++seq;start.disabled=true;start.hidden=true;
  try{
    audio=new AudioContext();await audio.resume();
    if(id!==seq)return;
    const stream=await navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true,autoGainControl:true,channelCount:1},video:false});
    if(id!==seq){stream.getTracks().forEach(t=>t.stop());return;}
    mic=stream;
    await audio.audioWorklet.addModule("capture.js");
    if(id!==seq)return;
    capture=new AudioWorkletNode(audio,"welco-capture");audio.createMediaStreamSource(mic).connect(capture);
    const silent=audio.createGain();silent.gain.value=0;capture.connect(silent).connect(audio.destination);
    capture.port.onmessage=e=>{
      if(!ready||socket?.readyState!==WebSocket.OPEN)return;
      if(socket.bufferedAmount>65536){if(++queued>25)lost();return;}
      queued=0;
      socket.send(JSON.stringify({realtimeInput:{audio:{data:btoa(String.fromCharCode(...new Uint8Array(e.data))),mimeType:"audio/pcm;rate=16000"}}}));
    };
    mic.getTracks().forEach(t=>t.onended=()=>{if(active)stop("마이크 연결이 끊겼어요.");});
    ticket();
  }catch(_){if(id===seq)stop("마이크를 열지 못했어요. 마이크 권한과 연결을 확인해 주세요.");}
};
document.getElementById("end").onclick=()=>stop("통화를 마쳤어요.",true);
window.endWelcoLive=()=>stop("통화를 마쳤어요.",true);
document.addEventListener("visibilitychange",()=>{if(document.hidden&&active)stop("통화를 마쳤어요.",true);});
window.addEventListener("pagehide",()=>{if(active)stop("통화를 마쳤어요.",true);});
