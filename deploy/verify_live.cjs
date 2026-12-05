/* Native audio input and output, with a new one-use ticket supplied through stdin. Node 22+. */
"use strict";
const fs = require("node:fs");
const path = require("node:path");
const { performance } = require("node:perf_hooks");
const { token, model, transport, state } = JSON.parse(fs.readFileSync(0, "utf8"));
const relay=transport==="vertex";
if (typeof WebSocket !== "function" || !(relay ? typeof state==="string" && /^[A-Za-z0-9_-]{43}$/.test(token) : token?.startsWith("auth_tokens/")))
  throw new Error("Node 22+ and a fresh Gemini Live ticket are required.");
const wav = fs.readFileSync(path.join(__dirname,"fixtures","walking-goal.wav"));
let pos = 12;
while (pos + 8 <= wav.length && wav.toString("ascii",pos,pos+4) !== "data") {
  const length = wav.readUInt32LE(pos+4);
  pos += 8+length+(length%2);
}
if(pos+8>=wav.length)throw new Error("Invalid synthetic speech WAV.");
const samples = wav.subarray(pos+8,pos+8+wav.readUInt32LE(pos+4));
let address;
if(relay){
  const origin=new URL(process.argv[2]);
  if(origin.protocol!=="https:" || !origin.hostname.endsWith(".run.app") || origin.port || origin.username || origin.password)
    throw new Error("A Cloud Run HTTPS origin is required.");
  address="wss://"+origin.host+"/voice/stream";
}else{
  address="wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained?access_token="+encodeURIComponent(token);
}
const socket = new WebSocket(address);
socket.binaryType="arraybuffer";
let awaitingGreeting=true, audioBytes=0, started=false, done=false, stopTime=0, firstAudio=0, transcript="", heard="";
const send = x=>socket.send(JSON.stringify(x));
const timeout=setTimeout(()=>finish(false,"Timed out waiting for a spoken answer."),52000);
function finish(ok, message) {
  if(done)return;
  done=true; clearTimeout(timeout);
  if(ok)console.log(message);else console.error(message);
  process.exitCode=ok?0:1;
  socket.close();
}
function failure(code, reason) {
  const text=String(reason||"").toLowerCase();
  if(Number(code)===402 || (text.includes("prepay") && text.includes("deplet")))
    return "prepayment_depleted";
  if(Number(code)===429 || text.includes("quota"))return "rate_limited";
  if(text==="provider_permission" || [401,403,1008].includes(Number(code)))return "provider_permission";
  return "provider_unavailable";
}
async function speak() {
  const stream=Buffer.concat([samples,Buffer.alloc(32000)]);
  for(let i=0;i<stream.length&&!done;i+=1280){
    if(!stopTime && i+1280>=samples.length)stopTime=performance.now();
    send({realtimeInput:{audio:{mimeType:"audio/pcm;rate=16000",data:stream.subarray(i,i+1280).toString("base64")}}});
    await new Promise(resolve=>setTimeout(resolve,40));
  }
  if(!done)send({realtimeInput:{audioStreamEnd:true}});
}
socket.onopen=()=>send(relay ? {ticket:token,state} : {setup:{model,generationConfig:{responseModalities:["AUDIO"]}}});
socket.onmessage=e=>{
  try{
    const msg=JSON.parse(typeof e.data === "string"?e.data:Buffer.from(e.data).toString("utf8"));
    if(msg.setupComplete && !started){
      started=true;
      send(relay ? {callStart:true} : {clientContent:{turns:[{role:"user",parts:[{text:"새 통화가 연결됐습니다. 지정된 첫 인사만 그대로 말하고 상대의 말을 기다리세요."}]}],turnComplete:true}});
    }
    if(msg.error){finish(false,"Gemini Live: "+failure(msg.error.code,msg.error.message));return;}
    const c=msg.serverContent||{};
    heard+=c.inputTranscription?.text||"";
    transcript+=c.outputTranscription?.text||"";
    for(const part of c.modelTurn?.parts||[])if(part.inlineData?.mimeType?.startsWith("audio/pcm")){
      if(!firstAudio)firstAudio=performance.now();
      audioBytes+=Buffer.from(part.inlineData.data,"base64").length;
    }
    if(c.turnComplete && audioBytes>0){
      if(awaitingGreeting){
        const greeting=transcript.replace(/\s/g,"");
        if(!/(웰시코기|웰시코르기)/.test(greeting)||!greeting.includes("건강")||!greeting.includes("필요")){
          finish(false,"The assistant did not introduce itself before the caller spoke.");return;
        }
        console.log("PASS Korean opening greeting before microphone input.");
        awaitingGreeting=false;audioBytes=0;firstAudio=0;transcript="";heard="";
        speak().catch(()=>finish(false,"Failed to send PCM audio."));return;
      }
      const recalled=/17|십\s*칠|seventeen/i.test(transcript);
      const ok=recalled && heard.trim().length>0;
      finish(ok,(ok?"PASS":"FAIL")+" Gemini Live speech-to-speech, "+audioBytes+" PCM bytes, first audio "+
        (stopTime?Math.round(firstAudio-stopTime)+"ms after prompt":"before prompt ended")+
        ", saved walking goal "+(recalled?"recalled":"missing")+".");
    }
  }catch{finish(false,"Malformed Gemini Live response.");}
};
socket.onclose=({code,reason})=>{if(!done)finish(false,"Gemini Live: "+failure(code,reason)+" (close "+code+", setup="+started+", audio_bytes="+audioBytes+").");};
