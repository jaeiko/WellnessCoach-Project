"use strict";
function mealOptions(){
  if(phoneBusy||inCall)return;
  if(!el("consent").checked){pendingChat=()=>mealOptions();document.body.classList.add("chat-options-open");if(!demo)return showPrivacy();return;}
  el("mealChoices").hidden=false;
}
on("mealOpen",mealOptions);on("closeMeal",()=>{el("mealChoices").hidden=true;});
async function readMeal(file) {
  if(!file||phoneBusy||inCall||!el("consent").checked)return;
  if(file.size>30*1024*1024)throw Error("사진이 커요. 작은 사진으로 다시 골라 주세요.");
  const epoch=threadEpoch, day=iso(new Date()), key=(typeof crypto.randomUUID === "function" ? crypto.randomUUID() : Array.from(crypto.getRandomValues(new Uint8Array(16)),n=>n.toString(16).padStart(2,"0")).join(""));
  el("mealChoices").hidden=true;phoneBusy=true;phoneThinking=true;renderPhoneChat();
  const url=URL.createObjectURL(file);
  try{
    const img=new Image();img.src=url;await img.decode();
    const scale=Math.min(1,1280/Math.max(img.naturalWidth,img.naturalHeight)),canvas=document.createElement("canvas");
    canvas.width=Math.max(1,Math.round(img.naturalWidth*scale));canvas.height=Math.max(1,Math.round(img.naturalHeight*scale));
    canvas.getContext("2d").drawImage(img,0,0,canvas.width,canvas.height);
    if(epoch!==threadEpoch||!el("consent").checked)return;
    const data=await api("meals/analyze",{jpeg:canvas.toDataURL("image/jpeg",.82).split(",")[1]});
    if(epoch!==threadEpoch||!el("consent").checked)return;
    const out=await applyPocket({op:"photo",id:key,day,photo:data});
    if(epoch!==threadEpoch)return;
    phoneThread.push({role:"user",text:"식사 사진 기록",onDevice:true},{role:"assistant",text:out.text,suggestions:out.suggestions||[],onDevice:true});
    phoneThread=phoneThread.slice(-40);await native("saveChat",{items:phoneThread,session});
  }finally{URL.revokeObjectURL(url);if(epoch===threadEpoch){phoneBusy=false;phoneThinking=false;renderPhoneChat();}}
}
for(const id of ["mealCamera","mealAlbum"])el(id).onchange=async e=>{
  const file=e.target.files?.[0];e.target.value="";
  try{await readMeal(file);}catch(err){status(err.message||"식사 사진을 저장하지 못했어요.");}
};
