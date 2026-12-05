/* Downsample the hardware clock without resetting fractional phase between blocks. */
class CapturePCM extends AudioWorkletProcessor {
  constructor() {
    super(); this.sum=0; this.count=0; this.phase=0; this.pcm=new Int16Array(640); this.at=0;
  }
  process(inputs) {
    const input=inputs[0]?.[0];
    if (!input) return true;
    for (const x of input) {
      this.sum+=x; this.count++; this.phase+=16000;
      if(this.phase>=sampleRate) {
        this.phase-=sampleRate;
        const y=Math.max(-1,Math.min(1,this.sum/this.count));
        this.pcm[this.at++]=Math.round(y*(y<0?32768:32767));this.sum=0;this.count=0;
        if(this.at===this.pcm.length) {
          this.port.postMessage(this.pcm.buffer,[this.pcm.buffer]);this.pcm=new Int16Array(640);this.at=0;
        }
      }
    }
    return true;
  }
}
registerProcessor("welco-capture",CapturePCM);
