/* Pure device rules. Both phone apps run this file with JSON data, without a network. */
var CoachPocket = (function () {
  "use strict";
  var labels = {hepatitis:"B형간염 보유 여부", heated:"궐련형 전자담배", liquid:"액상형 전자담배", peak:"가장 많이 마신 날", vigorous:"숨이 많이 찬 활동", strength:"근력 운동",goal:"건강 목표",limit:"활동할 때 주의할 점",routine:"생활 일정",diagnosis:"진단받은 질환",meds:"복용약",family:"가족력",smoking:"흡연",drinking:"음주",exercise:"운동 습관",allergy:"알레르기"};
  var fields = ["diagnosis","meds","family","hepatitis","smoking","heated","liquid","drinking","peak","vigorous","exercise","strength"];
  var questions = {hepatitis:"B형간염 바이러스 보유 여부를 알고 있나요? 모르면 ‘모름’으로 남길 수 있어요.",heated:"궐련형 전자담배를 쓴 적이 있나요? 사용한 기간과 하루 개수, 끊었다면 언제였는지 알려 주세요.",liquid:"액상형 전자담배를 사용한 적이 있나요? 있다면 최근 한 달에 며칠 썼나요?",peak:"지난 1년에 술을 가장 많이 마신 날, 어떤 술을 얼마나 마셨나요?",vigorous:"평소 숨이 많이 차는 활동을 일주일에 며칠, 하루 몇 분 하나요?",strength:"최근 일주일에 근력 운동을 며칠 했나요?",diagnosis:"진단받은 질환이 있나요?",meds:"지금 약으로 치료 중인 질환과 복용약이 있나요?",family:"가족이 진단받은 질환 중 적어둘 내용이 있나요?",smoking:"일반 담배를 지금까지 100개비 이상 피운 적이 있나요? 피웠다면 기간과 하루 개수, 끊었다면 언제였는지 적어 주세요.",drinking:"지난 1년에 얼마나 자주 술을 마셨나요? 보통 마시는 술 종류와 양도 알려 주세요.",exercise:"평소 조금 숨이 차는 활동을 일주일에 며칠, 하루 몇 분 하나요?"};
  var names = {"B형간염 보유 여부":"hepatitis","궐련형 전자담배":"heated","액상형 전자담배":"liquid","가장 많이 마신 날":"peak","숨이 많이 찬 활동":"vigorous","근력 운동":"strength","건강 목표":"goal","목표":"goal","활동 제한":"limit","생활 일정":"routine","진단받은 질환":"diagnosis","진단":"diagnosis","복용약":"meds","가족력":"family","흡연":"smoking","음주":"drinking","운동 습관":"exercise","알레르기":"allergy"};
  function fresh(s) {
    s = JSON.parse(JSON.stringify(s || {}));
    return {facts:s.facts || {}, meals:s.meals || [], mealNumbers:s.mealNumbers || {}, notes:s.notes || [], lastNote:s.lastNote || 0, days:s.days || [], form:s.form || null};
  }
  function round(n) { return Math.round(n*10)/10; }
  function summary(s, row, day) {
    if (!row || row.date !== day) return;
    var steps = row.steps, sleep = row.sleep;
    var valid = function(x) { return typeof x === "number" && isFinite(x) && x >= 0 && Math.floor(x) === x; };
    if (!valid(steps) && !valid(sleep)) return;
    var r = {date:day, source:String(row.source || "건강 앱").slice(0,50)};
    if (valid(steps)) r.steps=steps;
    if (valid(sleep)) r.sleep=sleep;
    s.days=s.days.filter(function(x){return x.date!==day;}).concat([r]).sort(function(a,b){return a.date.localeCompare(b.date);}).slice(-30);
  }
  function readingText(days) {
    var values=function(k){return days.map(function(d){return d[k];}).filter(function(n){return typeof n==="number";});};
    var parts=[], steps=values("steps"), sleep=values("sleep");
    var mean=function(a){return Math.round(a.reduce(function(x,y){return x+y;},0)/a.length);};
    if(steps.length) parts.push("걸음 기록 "+steps.length+"일, 기록한 날 평균 "+mean(steps)+"걸음");
    if(sleep.length) parts.push("수면 기록 "+sleep.length+"일, 기록한 날 평균 "+mean(sleep)+"분");
    return parts.length ? days[0].date+" ~ "+days[days.length-1].date+"\n"+parts.join("\n") : "";
  }
  function period(s,day) {
    var from=new Date(day+"T12:00:00Z"); from.setUTCDate(from.getUTCDate()-6);
    var start=from.toISOString().slice(0,10);
    return s.days.filter(function(d){return d.date>=start && d.date<=day;});
  }
  function totals(items) {
    var t={kcal:0,low:0,high:0,carbs:0,protein:0,fat:0};
    items.forEach(function(x){
      ["kcal","carbs","protein","fat"].forEach(function(k){t[k]+=x[k]*x.grams/100;});
      t.low+=x.kcal*x.low/100; t.high+=x.kcal*x.high/100;
    });
    Object.keys(t).forEach(function(k){t[k]=k==="kcal"||k==="low"||k==="high"?Math.round(t[k]):round(t[k]);});
    return t;
  }
  function mealText(m) {
    var t=totals(m.items);
    return m.day+" 식사 "+m.id+"\n"+m.items.map(function(x){return x.name+" 약 "+x.grams+"g";}).join(", ")+"\n약 "+t.kcal+" kcal ("+t.low+"~"+t.high+" kcal)\n탄수화물 "+t.carbs+"g, 단백질 "+t.protein+"g, 지방 "+t.fat+"g";
  }
  function applies(s,k) {
    if(k!=="peak")return true;
    var frequency=s.facts.drinking;
    return !frequency || !/^(?:비음주|금주|술을? (?:마시지 않음|안마심|안 마셔요)|전혀 안 마셔요|없음)$/.test(frequency.value);
  }
  function next(s) {return fields.filter(function(k){return applies(s,k) && !s.facts[k] && s.form.skip.indexOf(k)<0;})[0];}
  function plainReply(k,text) {
    if(!k)return false;
    if(/^(?:모름|몰라요|잘 모르겠어요)$/.test(text))return true;
    if(["diagnosis","meds","family","hepatitis","smoking","heated","liquid"].indexOf(k)>=0)
      return /^(없음|없어|없어요|없습니다|아니요|아니오|사용한 적 없어요|비흡연|비흡연자)$/.test(text);
    if(k==="drinking")return /^(?:비음주|금주|술을? (?:마시지 않음|안 마셔요)|전혀 안 마셔요)$/.test(text);
    return ["exercise","strength","vigorous"].indexOf(k)>=0 && /^(?:주\s*)?[0-7]\s*일(?:[, ]+하루\s*\d{1,3}\s*분)?$/.test(text);
  }
  function draft(s,day,records) {
    var lines=fields.map(function(k){var f=s.facts[k];return labels[k]+" · "+(!applies(s,k)?"해당 없음":f?f.value+" (직접 답변, "+f.date+")":"미작성");});
    var read=records?readingText(period(s,day)):"";
    return "공통 검진 문진 초안\n"+lines.join("\n")+(read?"\n\n참고할 기기 기록\n"+read:"");
  }
  function progress(s, day, allowed) {
    var k=next(s);
    if(!k){s.form=null;return {text:draft(s,day,allowed)+"\n\n내용을 확인한 뒤 공유할 수 있어요.",suggestions:["문진표 공유"]};}
    return {text:questions[k]+"\n다른 이야기를 해도 여기서 이어갈 수 있어요. 자세한 답은 ‘문진 답변: …’으로 적어 주세요.",suggestions:["모름","이 문항 건너뛰기","문진표 초안 보기"]};
  }
  function run(req) {
    var s=fresh(req.state), op=req.op||"turn", day=req.day, allow=!!req.records;
    var text=String(req.text||"").trim().replace(/^(?:웰코야|웰시코기야)[ ,.!~…]*/,"").trim().replace(/[.!?？]+$/,"");
    var spoken=text.match(/^(?:내\s*)?(건강 목표|목표|활동 제한|생활 일정|복용약|가족력|알레르기)(?:은|는|을|를)\s+(.{1,145}?)(?:이라고|라고|으로|로)\s*(?:기억해|정정해|고쳐|저장해)\s*줘$/);
    if(spoken)text=spoken[1]+": "+spoken[2];
    var remember=text.match(/^(.{2,160}?)[,.! ]+(?:이걸? |이 내용(?:을)? )?기억해\s*줘$/);
    if(op==="spoken"){
      if(!(spoken && ["건강 목표","목표","생활 일정"].indexOf(spoken[1])>=0) && !remember)return {};
      op="turn";
    }
    var result=null, key, match;
    function answer(t,more){result=more||{};result.text=t;}
    function fact(k,v){s.facts[k]={value:v.trim().slice(0,180),date:day,source:"직접 답변"};}
    if(op==="context"){
      var context={};
      if(allow){
        context.confirmed=s.facts;
        context.userNotes=s.notes.slice(-12);
        context.meals=s.meals.filter(function(m){return m.day===day;}).slice(-4).map(function(m){return {date:m.day,items:m.items.map(function(i){return i.name;}),estimate:totals(m.items)};});
        context.readings=period(s,day);
      }
      if(allow && req.practice)context.practice=req.practice;
      return {context:context};
    }
    if(op==="observe"){if(allow)summary(s,req.row,day);return {state:s};}
    if(op==="eraseReadings"){s.days=[];return {state:s};}
    if(op==="photo"){
      var photo=req.photo||{};
      if(!photo.items||!photo.items.length)return {text:"사진에서 음식을 알아보기 어려웠어요. 음식이 보이게 다시 찍어 주세요."};
      var id=String(req.id||"");
      if(!/^[A-Za-z0-9-]{4,48}$/.test(id))throw Error("사진 기록 번호를 확인해 주세요.");
      var saved=s.meals.filter(function(m){return m.key===id;})[0];
      if(!saved) {
        var index=s.meals.filter(function(m){return m.day===day;}).reduce(function(n,m){return Math.max(n,Number(m.id));},s.mealNumbers[day]||0)+1;
        s.mealNumbers[day]=index;
        saved={key:id,id:index,day:day,items:photo.items,note:String(photo.note||"").slice(0,180)};
        s.meals=s.meals.concat([saved]).slice(-100);
      }
      answer(mealText(saved)+"\n사진에 보이는 전체 양으로 추정해 기록했어요. "+(saved.note?saved.note+" ":"")+"‘식사 "+saved.id+"의 "+saved.items[0].name+" 100g으로 수정’처럼 고칠 수 있어요.",{suggestions:["식사 수정 방법","오늘 식사 기록 보여줘"]});
    }else if(op==="turn"){
      if(remember){
        var previous=s.notes.filter(function(n){return n.value===remember[1];})[0];
        if(!previous){previous={id:++s.lastNote,date:day,value:remember[1],source:"직접 요청"};s.notes=s.notes.concat([previous]).slice(-12);}
        answer("기억해 둘게요. 메모 "+previous.id+"에 ‘"+previous.value+"’라고 적었어요.");
      }else if(/^내 메모(?:를)?\s*(?:보여\s*줘|확인)$/.test(text)){
        answer(s.notes.length?s.notes.map(function(n){return "메모 "+n.id+" · "+n.value+" ("+n.date+")";}).join("\n"):"아직 기억해 달라고 한 메모가 없어요.");
      }else if((match=text.match(/^메모\s*(\d+)\s*(?:수정\s*[:：]\s*(.{1,160})|(삭제|지워\s*줘))$/))){
        var note=s.notes.filter(function(n){return n.id===Number(match[1]);})[0];
        if(!note)answer("그 번호의 메모가 없어요.");
        else if(match[2]){note.value=match[2];note.date=day;answer("메모 "+note.id+"을 ‘"+note.value+"’로 고쳤어요.");}
        else{s.notes=s.notes.filter(function(n){return n!==note;});answer("메모 "+note.id+"을 지웠어요.");}
      }else if(/^(?:(?:공통|건강|병원|검진)\s*)*(?:문진표|검진\s*설문)(?:를|을)?\s*(?:초안\s*)?(?:작성해\s*줘|채워\s*줘|만들어\s*줘|시작|준비해\s*줘)$/.test(text)){
        if(allow)summary(s,req.row,day);
        s.form={skip:[]}; var follow=progress(s,day,allow);
        answer((s.form?draft(s,day,allow)+"\n\n":"")+follow.text,{suggestions:follow.suggestions});
      }else if(/^(?:문진표|문진)\s*(?:초안\s*)?(?:보기|보여\s*줘|확인)$/.test(text)){
        answer(draft(s,day,allow),{suggestions:[s.form?"문진 이어서":"문진표 작성해줘","문진표 공유"]});
      }else if(/^(?:문진표|문진)\s*공유(?:해\s*줘)?$/.test(text)){
        var toShare=draft(s,day,allow);answer(toShare+"\n\n받을 앱과 사람을 직접 골라 주세요.",{shareText:toShare});
      }else if(s.form && plainReply(next(s),text)){
        fact(next(s),text);result=progress(s,day,allow);
      }else if(s.form&&/^(?:문진\s*답변\s*[:：]\s*(.{1,180})|이 문항 건너뛰기|문진 이어서|문진 중단)$/.test(text)){
        key=next(s);match=text.match(/^문진\s*답변\s*[:：]\s*(.{1,180})$/);
        if(text==="문진 중단"){s.form=null;answer("여기까지 적은 답변은 남겨뒀어요.");}
        else{if(key&&match)fact(key,match[1]);else if(key&&text==="이 문항 건너뛰기")s.form.skip.push(key);result=progress(s,day,allow);}
      }else if((match=text.match(/^(?:내\s*)?(건강 목표|목표|활동 제한|생활 일정|진단받은 질환|진단|복용약|가족력|흡연|음주|운동 습관|알레르기|B형간염 보유 여부|궐련형 전자담배|액상형 전자담배|가장 많이 마신 날|숨이 많이 찬 활동|근력 운동)(?:\s*(?:기록|정정|수정|기억))?\s*[:：]\s*(.{1,180})$/))){
        key=names[match[1]];fact(key,match[2]);answer(labels[key]+"에 ‘"+s.facts[key].value+"’라고 적었어요.");
      }else if((match=text.match(/^(?:내\s*)?(건강 목표|목표|활동 제한|생활 일정|복용약|가족력|흡연|음주|운동 습관|알레르기|진단|B형간염 보유 여부|궐련형 전자담배|액상형 전자담배|가장 많이 마신 날|숨이 많이 찬 활동|근력 운동)(?:\s*기록)?(?:을|를)?\s*(지워\s*줘|삭제해\s*줘|뭐였지|알려\s*줘|보여\s*줘)$/))){
        key=names[match[1]];if(/지워|삭제/.test(match[2])){delete s.facts[key];answer(labels[key]+" 기록을 지웠어요.");}else answer(s.facts[key]?labels[key]+"에 ‘"+s.facts[key].value+"’라고 "+s.facts[key].date+"에 알려줬어요.":"아직 직접 알려준 "+labels[key]+" 기록이 없어요.");
      }else if(/^내 (?:건강 프로필|건강 정보|기억)(?:를|을)?\s*(?:보여\s*줘|확인)$/.test(text)){
        var list=Object.keys(s.facts).map(function(k){return labels[k]+" — "+s.facts[k].value+" ("+s.facts[k].date+")";});
        answer((list.length?list.join("\n"):"아직 적어둔 내용이 없어요.")+"\n‘건강 목표: 점심 후 걷기’처럼 적거나 ‘건강 목표 지워줘’로 지울 수 있어요.");
      }else if(/^(?:이번\s*주|최근\s*7일|내)\s*건강\s*(?:분석|요약)(?:을|를)?\s*(?:보여\s*줘|해\s*줘|알려\s*줘)?$/.test(text)){
        if(allow)summary(s,req.row,day);
        answer(allow?(readingText(period(s,day))||"이번 주에 확인한 기기 기록이 없어요."):"기록 연결에서 함께 볼 항목을 먼저 골라 주세요.");
      }else if(/^(?:(?:오늘|내)\s*)?(?:식사|식단|음식)\s*(?:사진|촬영)(?:으로)?\s*(?:기록|찍기|찍을래|기록해\s*줘)?$/.test(text)){
        answer("입력창 옆 ‘식사 사진’을 눌러 찍거나 골라 주세요. 열량과 영양소는 추정값으로 기록해요.",{photo:true});
      }else if(/^(?:(오늘|어제|최근|내)\s*)?(?:식사|식단)(?:\s*기록)?(?:을|를)?\s*(?:보여\s*줘|알려\s*줘|보기)$/.test(text)){
        var selected=day;if(/^어제/.test(text)){var prev=new Date(day+"T12:00:00Z");prev.setUTCDate(prev.getUTCDate()-1);selected=prev.toISOString().slice(0,10);}
        var meals=s.meals.filter(function(m){return /^최근|^내/.test(text)||m.day===selected;}).slice(-6);
        answer(meals.length?meals.map(mealText).join("\n\n"):"해당 기간에 기록한 식사가 없어요.");
      }else if((match=text.match(/^(?:(\d{4}-\d\d-\d\d)\s*)?식사\s*(\d+)(?:의)?\s+(.{1,38}?)\s+성분\s*[:：]\s*(.{1,38}?)\s+(\d{1,4})g[, ]+(\d+(?:\.\d+)?)\s*kcal[, ]+탄수화물\s*(\d+(?:\.\d+)?)g[, ]+단백질\s*(\d+(?:\.\d+)?)g[, ]+지방\s*(\d+(?:\.\d+)?)g$/i))){
        var meal=s.meals.filter(function(m){return m.day===(match[1]||day)&&m.id===Number(match[2]);})[0];
        var entries=meal?meal.items.filter(function(x){return x.name===match[3].trim();}):[];
        var amount=Number(match[5]), density=function(i){return Number(match[i])*100/amount;};
        if(entries.length!==1)answer("해당 음식 하나를 찾을 수 없어요. 식사 번호와 이름을 확인해 주세요.");
        else if(amount<1||amount>3000||density(6)>950||density(7)+density(8)+density(9)>102)answer("먹은 양 전체의 열량과 영양소를 제품 표시와 함께 다시 확인해 주세요.");
        else{
          var item=entries[0];item.name=match[4].trim();item.grams=item.low=item.high=item.originalGrams=amount;
          item.kcal=density(6);item.carbs=density(7);item.protein=density(8);item.fat=density(9);item.portionSource="직접 수정";
          answer("음식과 영양 성분을 고쳤어요.\n"+mealText(meal));
        }
      }else if((match=text.match(/^식사\s*(\d+)의\s+(.{1,38}?)\s+(?:제외|빼\s*줘)$/))){
        var target=s.meals.filter(function(m){return m.day===day && m.id===Number(match[1]);})[0];
        var foodName=match[2].trim();
        if(!target || target.items.filter(function(item){return item.name===foodName;}).length!==1)answer("식사 번호와 뺄 음식의 이름을 확인해 주세요.");
        else {
          target.items=target.items.filter(function(item){return item.name!==foodName;});
          if(target.items.length)answer(foodName+"을 뺀 뒤 다시 계산했어요.\n"+mealText(target));
          else {s.meals=s.meals.filter(function(m){return m!==target;});answer("남은 음식이 없어 해당 식사 기록을 지웠어요.");}
        }
      }else if(/^식사\s*(?:기록)?\s*수정\s*(?:방법|도움말)$/.test(text)){
        answer("사진에 나온 양을 기준으로 추정해요. 실제 먹은 양은 ‘식사 1의 밥 100g으로 수정’, 먹지 않은 음식은 ‘식사 1의 밥 제외’로 고칠 수 있어요. 제품 표시가 있다면 ‘식사 1의 밥 성분: 현미밥 150g, 210kcal, 탄수화물 40g, 단백질 4g, 지방 2g’처럼 적어요.");
      }else if((match=text.match(/^(?:(\d{4}-\d\d-\d\d)\s*)?식사\s*(\d{1,3})(?:번)?(?:의)?\s+(.{1,45}?)\s+(\d{1,4})(?:\s*(?:그램|g))(?:으로|로)?\s*(?:수정|바꿔\s*줘)$/i))||
               (match=text.match(/^(?:(\d{4}-\d\d-\d\d)\s*)?식사\s*(\d{1,3})(?:번)?(?:의)?\s+(.{1,45}?)\s+(반)(?:만)?\s*(?:먹었어|먹었어요)$/))||
               (match=text.match(/^()()(.{1,45}?)(?:은|는|을|를)\s*(반)만\s*먹었(?:어|어요)$/))){
        var date=match[1]||day, number=match[2], name=match[3].trim(), matches=s.meals.filter(function(m){return m.day===date&&(!number||m.id===Number(number));});
        var pairs=[];matches.forEach(function(m){m.items.forEach(function(x){if(x.name===name||x.name.indexOf(name)>=0)pairs.push([m,x]);});});
        if(pairs.length!==1)answer("어느 식사인지 확인이 필요해요. ‘오늘 식사 기록 보여줘’로 번호와 음식 이름을 확인해 주세요.");
        else {var it=pairs[0][1], half=match[4]==="반", g=half?Math.max(1,Math.round((it.originalGrams||it.grams)/2)):Number(match[4]);
          if(g<1||g>3000)answer("음식 한 가지의 양을 1~3000g 사이로 알려 주세요.");
          else {it.originalGrams=it.originalGrams||it.grams;it.grams=g;it.low=g;it.high=g;it.portionSource="직접 수정";answer("양을 고쳤어요.\n"+mealText(pairs[0][0]));}}
      }else if((match=text.match(/^(?:(\d{4}-\d\d-\d\d)\s*)?식사\s*(\d{1,3})(?:번)?\s*(?:기록)?\s*(?:삭제|지워\s*줘)$/))){
        var before=s.meals.length;s.meals=s.meals.filter(function(m){return m.day!==(match[1]||day)||m.id!==Number(match[2]);});answer(before===s.meals.length?"해당 식사를 찾지 못했어요.":"해당 식사 기록을 지웠어요.");
      }
    }
    if(result)result.state=s;
    return result||{};
  }
  return {run:run,totals:totals};
})();
function coachPocketJSON(input) { return JSON.stringify(CoachPocket.run(JSON.parse(input))); }
