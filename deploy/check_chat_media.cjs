/* Exercise the shipped UI in Chromium with synthetic device data and media responses. */
"use strict";
const {chromium}=require("playwright");
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path"),http=require("node:http");
const root=path.resolve(__dirname,"..");
const mobile=name=>fs.readFileSync(path.join(root,"mobile-ui",name),"utf8");
const fixtures=path.join(__dirname,"fixtures");
const mime={".html":"text/html",".js":"text/javascript",".css":"text/css",".webp":"image/webp"};
const server=http.createServer((req,res)=>{
  const [prefix,filename]=new URL(req.url,"http://localhost").pathname.slice(1).split("/");
  if(!/^[A-Za-z0-9_.-]+$/.test(filename||"")||!["chat","call"].includes(prefix)){res.writeHead(404).end();return;}
  const file=path.join(root,prefix==="chat"?"mobile-ui":"backend-python/live_audio",filename);
  if(!fs.existsSync(file)){res.writeHead(404).end();return;}
  res.writeHead(200,{"Content-Type":mime[path.extname(file)]||"text/plain"});fs.createReadStream(file).pipe(res);
});
async function main(){
  await new Promise(ok=>server.listen(0,"127.0.0.1",ok));const origin="http://127.0.0.1:"+server.address().port;
  const browser=await chromium.launch({executablePath:process.env.WELLNESS_CHROMIUM||undefined,args:["--no-sandbox","--use-fake-device-for-media-stream","--use-fake-ui-for-media-stream"]});
  try{
    const page=await browser.newPage({viewport:{width:390,height:844},timezoneId:"Asia/Seoul"});
    const day="2026-12-05",calls=[],state={pocket:{},chatThread:[],chatHealth:true};
    await page.clock.setFixedTime(new Date(day+"T12:00:00+09:00"));
    await page.exposeFunction("device",async(action,data)=>{
      if(action==="bootstrap")return {...state,commandRules:mobile("chat-commands.tsv"),guideCards:JSON.parse(mobile("health-guides.json")),date:day,consent:true,chatHome:true,demo:false,chatSession:"synthetic_test"};
      if(action==="chatToday")return {date:data.date||day,steps:0,sleep:null};
      if(action==="week")return [{date:day,steps:0},{date:"2026-12-04",steps:1000,sleep:402}];
      if(action==="pocket")state.pocket=data.state;
      if(action==="saveChat")state.chatThread=data.items;
      if(action==="chatHealth")state.chatHealth=data.enabled;
      if(action==="api"){
        calls.push(data.route);
        if(data.route!=="meals/analyze")throw Error("Unexpected model call during deterministic journey.");
        assert.ok(data.payload.jpeg.length>100);
        return {items:[{name:"커피",grams:200,low:120,high:280,kcal:40,carbs:5,protein:2,fat:1}],note:"컵의 깊이에 따라 양이 달라져요."};
      }
      return null;
    });
    await page.addInitScript(()=>{window.webkit={messageHandlers:{wellness:{postMessage:async({id,action,data})=>{
      try{window.wellnessReply(id,await window.device(action,data),null);}catch{window.wellnessReply(id,null,"fixture failed");}
    }}}};});
    await page.goto(origin+"/chat/index.html");await page.waitForSelector("#chatComposer",{state:"visible"});
    for(const [w,h] of [[320,568],[390,844],[360,365],[740,360]]){
      await page.setViewportSize({width:w,height:h});await page.waitForFunction(h=>Math.abs(parseFloat(getComputedStyle(document.body).getPropertyValue("--chat-height"))-h)<2,h);
      const size=await page.evaluate(()=>{const c=document.querySelector("#chatComposer").getBoundingClientRect(),i=document.querySelector("#chatInput").getBoundingClientRect();return {overflow:document.documentElement.scrollWidth>innerWidth,visible:c.bottom<=innerHeight+2 && c.top>=0,width:i.width};});
      assert.ok(!size.overflow&&size.visible&&size.width>=80,JSON.stringify({w,h,size}));
    }
    await page.setViewportSize({width:390,height:844});
    const ask=text=>page.evaluate(t=>phoneSend(t),text);
    await ask("건강 목표: 점심 뒤 17분 걷기");
    const times=[];
    for(let i=0;i<42;i++){
      const t=performance.now();assert.equal(await ask("오늘 몇 걸음 걸었어?"),"0걸음이에요.");times.push(performance.now()-t);
    }
    await ask("내 건강 목표는 오후에 9분 걷기로 기억해 줘");
    assert.equal((await page.evaluate(()=>welcoVoicePayload())).context.confirmed.goal.value,"오후에 9분 걷기");
    await page.getByRole("button",{name:"기록 연결",exact:true}).or(page.getByRole("button",{name:"연결한 기록",exact:true})).first().click();
    await page.locator("#openCheckup").click();await page.waitForFunction(()=>!phoneBusy);
    await ask("없어요");await ask("근처 내과 찾아줘");assert.match(await ask("문진 이어서"),/복용약/);
    await ask("문진 답변: 합성 예시약");assert.match(await ask("문진표 초안 보기"),/합성 예시약/);
    await page.locator("#mealOpen").click();await page.locator("#mealAlbum").setInputFiles(path.join(fixtures,"coffee.jpg"));
    await page.waitForFunction(()=>!phoneBusy && phoneThread.at(-1)?.text.includes("200g"));
    assert.match(await ask("커피는 반만 먹었어"),/100g/);
    await page.reload();await page.waitForSelector("#chatComposer",{state:"visible"});
    assert.match(await ask("오늘 식사 기록 보여줘"),/100g/);
    assert.equal(calls.join(","),"meals/analyze");
    times.sort((a,b)=>a-b);
    console.log("PASS chat UI: corrected goal after 42 turns, interrupted checkup, photo upload, portion edit/restart, four viewports. Local fact p50="+times[21].toFixed(1)+"ms p95="+times[39].toFixed(1)+"ms (Chromium + synthetic native bridge).");
    const ctx=await browser.newContext({permissions:["microphone"]});const live=await ctx.newPage();
    await live.addInitScript(()=>{
      window.events=[];window.frameSizes=[];window.greetingCount=0;window.WelcoLive={post(raw){let ev=JSON.parse(raw);window.events.push(ev);if(ev.type==="ticket")queueMicrotask(()=>window.receiveTicket({token:"A".repeat(43),model:"gemini-3.8-live",transport:"vertex",state:"fixture-state"}));}};
      const get=navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
      navigator.mediaDevices.getUserMedia=async opts=>{const stream=await get(opts);window.tracks=stream.getTracks();return stream;};
      window.WebSocket=class {
        static OPEN=1;readyState=1;bufferedAmount=0;
        constructor(url){window.socketURL=url;window.wire=this;queueMicrotask(()=>this.onopen?.());}
        receive(obj){this.onmessage?.({data:JSON.stringify(obj)});}
        send(raw){let msg=JSON.parse(raw);if(msg.ticket==="A".repeat(43)&&msg.state==="fixture-state")this.receive({setupComplete:{}});if(msg.callStart)window.greetingCount++;if(msg.realtimeInput)window.frameSizes.push(atob(msg.realtimeInput.audio.data).length);}
        close(){this.readyState=3;}
      };
    });
    await live.goto(origin+"/call/index.html");await live.locator("#start").click();
    await live.waitForFunction(()=>window.frameSizes.length>=3);assert.equal(await live.evaluate(()=>window.greetingCount),1);assert.equal(await live.evaluate(()=>window.frameSizes[0]),1280);assert.equal(await live.evaluate(()=>window.socketURL),"wss://"+new URL(origin).host+"/voice/stream");
    await live.evaluate(()=>wire.receive({serverContent:{inputTranscription:{text:"오늘 목표"},outputTranscription:{text:"점심 뒤 걷기"},modelTurn:{parts:[{inlineData:{mimeType:"audio/pcm;rate=24000",data:btoa("\0".repeat(48000))}}]}}}));
    await live.waitForFunction(()=>document.querySelector("#phase").textContent.includes("말하고"));
    await live.evaluate(()=>wire.receive({serverContent:{interrupted:true}}));
    await live.waitForFunction(()=>events.some(x=>x.type==="turn"&&x.interrupted&&x.user==="오늘 목표"));
    await live.locator("#end").click();await live.waitForFunction(()=>tracks.every(t=>t.readyState==="ended")&&events.some(e=>e.type==="end"));
    const beforeTickets=await live.evaluate(()=>events.filter(e=>e.type==="ticket").length);
    await live.locator("#start").click();await live.waitForFunction(()=>wire && tracks.some(t=>t.readyState==="live") && document.querySelector("#phase").textContent==="듣고 있어요");
    await live.evaluate(()=>wire.onclose({code:1011,reason:"Your prepayment credits are depleted."}));
    await live.waitForFunction(()=>tracks.every(t=>t.readyState==="ended")&&document.querySelector("#phase").textContent.includes("채팅"));
    assert.equal(await live.evaluate(()=>events.filter(e=>e.type==="ticket").length),beforeTickets+1);
    console.log("PASS provider decline: microphone stopped immediately, no automatic reconnect.");
    console.log("PASS live UI: actual browser capture, 16 kHz PCM frames, playback interruption, transcript bridge, microphone stopped on hangup (simulated provider).");
  } finally {await browser.close();server.close();}
}
main().catch(e=>{console.error(e);server.close();process.exitCode=1;});
