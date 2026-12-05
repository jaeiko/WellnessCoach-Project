// Replays the shipping web chat. Native sensor readings and dates are synthetic.
const fs = require("node:fs"), path = require("node:path"), readline = require("node:readline");
const {spawn} = require("node:child_process");
const assert = require("node:assert/strict");
const {chromium} = require("playwright");
const [origin, output, appRoot = path.resolve(__dirname, "..")] = process.argv.slice(2);
if (!origin || !output) throw Error("Usage: node deploy/replay_health_journeys.cjs HTTPS_CLOUD_RUN OUTPUT_DIRECTORY [APP_ROOT]");
const cases = require("./health_journeys.json").filter(p=>!process.env.WELLNESS_CASE || p.id===process.env.WELLNESS_CASE);
if (!cases.length) throw Error("Unknown persona");
const assets = path.resolve(appRoot, "mobile-ui");
const read = name => fs.readFileSync(path.join(assets, name), "utf8");
fs.mkdirSync(output, {recursive:true});

async function layout(page, name) {
  const rows = [];
  for (const [width,height] of [[320,568],[390,844],[360,365],[740,360]]) {
    await page.setViewportSize({width,height});
    await page.waitForFunction(h => Math.abs(parseFloat(getComputedStyle(document.body).getPropertyValue("--chat-height"))-h)<2,height);
    const metrics = await page.evaluate(() => {
      const box = id => document.getElementById(id).getBoundingClientRect();
      const input = box("chatComposer"), welcome = box("chatWelcome"), header = box("chatTools");
      return {overflow:document.documentElement.scrollWidth>innerWidth+1, composerVisible:input.top>=0&&input.bottom<=innerHeight+1,
        spaceBeforeWelcome:Math.round(welcome.top-header.bottom), introTop:Math.round(document.querySelector(".corgi-intro").getBoundingClientRect().top), firstActionTop:Math.round(document.querySelector(".chat-prompts").getBoundingClientRect().top), inputTop:Math.round(input.top), visibleChips:document.querySelector(".chat-prompts").innerText.replace(/\n/g," / ")};
    });
    rows.push({width,height,...metrics});
    if (width===390||height===365) await page.screenshot({path:path.join(output,name+"-"+width+"x"+height+".png")});
  }
  await page.setViewportSize({width:390,height:760});
  return rows;
}
async function run(p) {
  const result={id:p.id,persona:p.name,turns:[],deleted:false};
  const child=spawn(process.env.PYTHON||"python3",[path.join(__dirname,"health_journey_bridge.py"),origin], {stdio:["pipe","pipe","inherit"]});
  const exit=new Promise((resolve,reject)=>{child.on("close",resolve);child.on("error",reject);});
  const lines=readline.createInterface({input:child.stdout})[Symbol.asyncIterator]();
  async function recv(){const entry=await lines.next();if(entry.done)throw Error("Live bridge closed");return JSON.parse(entry.value);}
  let browser,ready=false, stale=false, day="2026-12-05", calls=[], actions=[];
  const state={tasks:p.legacy||[],practiceLog:[],chatThread:[],chatHealth:true,chatSession:"journey_"+p.id};
  try {
    ready=(await recv()).ready;assert.ok(ready);
    const options={headless:true,args:["--no-sandbox","--disable-dev-shm-usage"]};
    if(process.env.WELLNESS_CHROMIUM) options.executablePath=process.env.WELLNESS_CHROMIUM;
    browser=await chromium.launch(options);
    const page=await browser.newPage({viewport:{width:390,height:760},isMobile:true,hasTouch:true,timezoneId:"Asia/Seoul"});
    await page.clock.setFixedTime(new Date(day+"T12:00:00+09:00"));
    await page.exposeFunction("deviceCall",async (action, data)=>{
      actions.push(action);
      if(action==="bootstrap") return {...state,date:day,demo:false,chatHome:true,consent:true,commandRules:read("chat-commands.tsv"),coachStyle:read("coach-voice.txt"),guideCards:fs.existsSync(path.join(assets,"health-guides.json"))?JSON.parse(read("health-guides.json")):[]};
      if(action==="chatToday")return {date:stale?"2026-12-04":(data.date||day),...p.record};
      if(action==="chatHealth"){state.chatHealth=data.enabled;return null;}
      if(action==="tasks"){state.tasks=data.items;return null;}
      if(action==="practiceLog"){state.practiceLog=data.items;return null;}
      if(action==="saveChat"){state.chatThread=data.items;return null;}
      if(action==="api"){
        calls.push(data);
        child.stdin.write(JSON.stringify(data)+"\n");
        const response=await recv();if(response.error)throw Error(response.error);return response.value;
      }
      return null;
    });
    await page.addInitScript(()=>{window.webkit={messageHandlers:{wellness:{async postMessage({id,action,data}){
      try{const result=await window.deviceCall(action,data);window.wellnessReply(id,result,null);}
      catch(e){window.wellnessReply(id,null,e.message);}
    }}}};});
    const url="file://"+path.join(assets,"index.html");
    await page.goto(url);await page.locator("#chatInput").waitFor();await page.waitForFunction(()=>phoneHome);
    if(p.id==="night") result.layout=await layout(page,p.id);
    for(const item of p.turns){
      const step=typeof item==="string"?{text:item}:item;
      if(step.nextDay){day="2026-12-06";await page.clock.setFixedTime(new Date(day+"T12:00:00+09:00"));}
      if(step.nextDay||step.restart){await page.reload();await page.waitForFunction(()=>phoneHome);}
      if("health" in step)await page.evaluate(async on=>{const el=document.getElementById("chatHealthUse");el.checked=on;await el.onchange();},step.health);
      if("stale" in step)stale=step.stale;
      calls=[];actions=[];
      const start=Date.now();
      await page.locator("#chatInput").fill(step.text);
      const n=await page.locator("#chatHistory .from-coach").count();
      await page.locator("#chatSend").click();
      await page.waitForFunction(n=>!phoneBusy&&(document.querySelectorAll("#chatHistory .from-coach").length>n||document.getElementById("chatInput").value.length>0),n,{timeout:110000});
      const turn=await page.evaluate(()=>({text:document.getElementById("chatInput").value?"":(phoneThread.at(-1)?.text||""),map:phoneThread.at(-1)?.map||null,emergency:!!phoneThread.at(-1)?.emergency,share:!!phoneThread.at(-1)?.shareText,source:phoneThread.at(-1)?.source||null,failed:!!document.getElementById("chatInput").value}));
      result.turns.push({day,question:step.text,...turn,ms:Date.now()-start,routes:calls.map(c=>c.route),sent:calls.map(c=>c.payload),device:actions.filter(v=>["practiceLog","tasks","shareText","open","emergencyDial"].includes(v)),practice:structuredClone(state.practiceLog),legacy:[...state.tasks]});
      fs.writeFileSync(path.join(output,p.id+".json"),JSON.stringify(result,null,2));
    }
  }finally{
    child.stdin.end();
    try{if(ready){result.deleted=(await recv()).deleted===true;assert.ok(result.deleted);}assert.equal(await exit,0);}
    finally{if(browser)await browser.close();fs.writeFileSync(path.join(output,p.id+".json"),JSON.stringify(result,null,2));}
  }
  console.log(p.id,result.turns.length,"turns, deleted",result.deleted);
}
(async()=>{const r=await Promise.allSettled(cases.map(run));for(const x of r)if(x.status==="rejected"){console.error(x.reason);process.exitCode=1;}})();
