const fs=require("node:fs"), path=require("node:path"), assert=require("node:assert/strict");
const {chromium}=require("playwright");
const [root, output]=process.argv.slice(2);
const assets=path.resolve(root,"mobile-ui");
const read=file=>fs.readFileSync(path.join(assets,file),"utf8");
const guideFile=path.join(assets,"health-guides.json");
(async()=>{
  fs.mkdirSync(output,{recursive:true});
  const browser=await chromium.launch({headless:true,executablePath:process.env.WELLNESS_CHROMIUM||undefined,args:["--no-sandbox","--disable-dev-shm-usage"]});
  const rows=[];
  try{
    for(const colorScheme of ["light","dark"]){
      const page=await browser.newPage({isMobile:true,hasTouch:true,colorScheme});
      const bootstrap={commandRules:read("chat-commands.tsv"),coachStyle:read("coach-voice.txt"),guideCards:fs.existsSync(guideFile)?JSON.parse(read("health-guides.json")):[],
        date:"2026-12-05",chatHome:true,chatSession:"ui_local",consent:false,chatHealth:false};
      await page.addInitScript(data=>{window.webkit={messageHandlers:{wellness:{postMessage({id,action}){queueMicrotask(()=>window.wellnessReply(id,action==="bootstrap"?data:null,null));}}}};},bootstrap);
      await page.goto("file://"+path.join(assets,"index.html"));await page.locator("#chatInput").waitFor();
      for(const [width,height] of [[320,568],[390,844],[360,365],[740,360]]){
        await page.setViewportSize({width,height});
        await page.waitForFunction(h=>Math.abs(parseFloat(getComputedStyle(document.body).getPropertyValue("--chat-height"))-h)<2,height);
        await page.evaluate(()=>document.fonts.ready);
        const m=await page.evaluate(()=>{
          const b=s=>document.querySelector(s).getBoundingClientRect();
          return {firstActionTop:Math.round(b(".chat-prompts button").top),headerBottom:Math.round(b("nav").bottom),
            composerTop:Math.round(b("#chatComposer").top),composerBottom:Math.round(b("#chatComposer").bottom),
            firstChipVisible:b(".chat-prompts button").bottom<=b("#chatWelcome").bottom&&b(".chat-prompts button").bottom<=b("#chatComposer").top,
            overflow:document.body.scrollWidth>innerWidth+1,
            minChipHeight:Math.min(...[...document.querySelectorAll(".chat-prompts button")].map(e=>e.getBoundingClientRect().height))};
        });
        assert.ok(!m.overflow&&m.composerBottom<=height+1&&m.composerTop>=0,JSON.stringify(m));
        rows.push({colorScheme,width,height,...m});
        if(colorScheme==="light"&&width===390) await page.screenshot({path:path.join(output,"home.png")});
      }
      await page.setViewportSize({width:360,height:365});
      await page.locator("#chatInput").focus();
      assert.ok(await page.locator("#chatSend").isVisible());
      if(fs.existsSync(guideFile)&&colorScheme==="light") {
        await page.setViewportSize({width:390,height:760});
        await page.locator("#chatInput").blur();
        await page.evaluate(()=>{practiceLog=[{guideId:"eyes",title:"눈 쉬기",started:"2026-01-01",status:"active",closed:""}];renderPhoneChat();});
        assert.equal(await page.locator("#practiceCheckin").isVisible(),true);
        await page.screenshot({path:path.join(output,"followup.png")});
        await page.locator("#practiceLater").click();
        await page.waitForFunction(()=>document.getElementById("practiceCheckin").hidden);
        const saved=await page.evaluate(()=>practiceLog);
        assert.equal(saved[0].status,"active");
        await page.reload();await page.waitForFunction(()=>phoneHome);
        await page.evaluate(log=>{practiceLog=log;renderPhoneChat();},saved);
        assert.equal(await page.locator("#practiceCheckin").isVisible(),false);
        await page.evaluate(()=>{practiceLog[0].snoozed="2026-01-02";renderPhoneChat();});
        await page.locator("#practiceDone").click();
        await page.waitForFunction(()=>practiceLog[0].status==="done");
        assert.equal(await page.locator("#practiceCheckin").isVisible(),false);
        fs.writeFileSync(path.join(output,"followup.json"),JSON.stringify({offered:true,snoozeSurvivesReload:true,returnsAnotherDay:true,completesOnce:true}));
      }
      await page.close();
    }
  } finally {await browser.close();}
  fs.writeFileSync(path.join(output,"layout.json"),JSON.stringify(rows,null,2));
  console.log(rows.length,"layout checks completed");
})().catch(e=>{console.error(e.message);process.exitCode=1;});
