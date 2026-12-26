// Reproducible offline fit. Run node tools/train-automix.cjs. No audio, network or app data needed.
// Predict seam cost from the features available in cached spectral frames.
// Each pair has the same musical material across candidate fades. Center within
// pairs to learn ordering, not which genres have higher average energy.
"use strict";
const N=32, S=96, TAU=2*Math.PI;
let seed;
function rng(){seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed/4294967296}
function deck(intro, base, beat){
  const ramp=.04+.9*rng(), tail=.04+.96*rng(), loud=.45+.52*rng();
  const attack=.06+.38*rng(), phase=rng(), phrase=rng()*TAU;
  const bass=.04+.78*rng(), mid=.18+.75*rng(), noise=.025+.27*rng();
  const t1=rng()*TAU,t2=rng()*TAU;
  return Array.from({length:N+1},(_,i)=>{
    const t=i/N, edge=intro?t:1-t;
    const env=loud*(.86+.14*Math.cos(phrase+t*6))*(tail+(1-tail)*Math.min(1,edge/ramp));
    const kick=Math.exp(-8*((phase+i/beat)%1))*attack;
    const low=bass*env+kick, body=mid*env, high=noise*env;
    const pcm=new Float64Array(S); let sum=0;
    for(let j=0;j<S;j++){
      const x=TAU*base*(i+j/S);
      const v=low*Math.sin(x+t1)+body*Math.sin(4*x+t2)+high*(rng()*2-1);
      pcm[j]=v;sum+=v*v;
    }
    const total=low+body+high;
    return {pcm,e:Math.sqrt(sum/S),low:low/total,mid:body/total,onset:Math.min(1.5,4*kick),bassRms:low/Math.SQRT2,bodyRms:body/Math.SQRT2};
  });
}
function pair(){
  const loop=rng()<.5, base=1.2+rng()*2.1, beat=2.3+rng()*5;
  const a=deck(false,base,beat), b=deck(true,loop?base:1.2+rng()*2.1,beat*(.93+.14*rng()));
  const head=a.slice(0,4).reduce((s,f)=>s+f.e,0)/4;
  const tail=b.slice(-4).reduce((s,f)=>s+f.e,0)/4;
  const rows=[];
  for(const rho of loop?[1,.55,.25]:[0]) for(const bias of [0,.06,-.06,.12,-.12,.18,-.18]){
    let err=0,dip=0,step=0,bass=0,body=0,hit=0,over=0,last=0;
    let dev=0,hole=0,slew=0,mask=0,clip=0,prev=0;
    for(let i=0;i<=N;i++){
      const t=i/N, p=t+4*t*(1-t)*bias, theta=p*p*(3-2*p)*TAU/4;
      const norm=Math.sqrt(1+rho*Math.sin(2*theta)), x=Math.cos(theta)/norm, y=Math.sin(theta)/norm;
      const l=a[i],r=b[i], u=l.e*x, v=r.e*y;
      const target=head+(tail-head)*t, rms=Math.sqrt(u*u+v*v);
      err+=Math.abs(rms-target);dip=Math.max(dip,target-rms);if(i)step+=Math.abs(rms-last);last=rms;
      bass+=Math.min(l.low*u,r.low*v); body+=Math.min(l.mid*u,r.mid*v);
      hit+=Math.min(u*l.onset,v*r.onset);over+=Math.max(0,u+v-.78);
      // Offline objective: mix and measure sample peaks, RMS discontinuity,
      // and overlapping instrument amplitudes (not available at inference).
      let sq=0;
      for(let j=0;j<S;j++){
        const z=x*l.pcm[j]+y*r.pcm[j];
        sq+=z*z;clip+=Math.max(0,Math.abs(z)-.97)**2;
      }
      const actual=Math.sqrt(sq/S);
      dev+=Math.abs(actual-target);hole=Math.max(hole,target-actual);
      if(i)slew+=Math.abs(actual-prev);prev=actual;
      mask+=Math.min(x*l.bassRms,y*r.bassRms)+.62*Math.min(x*l.bodyRms,y*r.bodyRms);
    }
    rows.push({f:[err/(N+1),dip,step/N,bass/(N+1),body/(N+1),hit/(N+1),over/(N+1)],
      loss:(dev+8*clip/S+.24*mask)/(N+1)+.25*hole+.54*slew/N,bias,rho});
  }
  return rows;
}
const dim=7, G=Array.from({length:dim},()=>Array(dim).fill(0)), rhs=Array(dim).fill(0);
seed=713526;
let count=0;
for(let p=0;p<4096;p++){
  const rows=pair(), avg=Array(dim).fill(0);count+=rows.length;
  for(const {f} of rows)for(let i=0;i<dim;i++)avg[i]+=f[i]/rows.length;
  for(const {f,loss} of rows)for(let i=0;i<dim;i++){
    const d=f[i]-avg[i];rhs[i]+=d*loss;
    for(let j=0;j<dim;j++)G[i][j]+=d*(f[j]-avg[j]);
  }
}
const w=Array(dim).fill(0);
function dot(a,b){return a.reduce((s,v,i)=>s+v*b[i],0)}
for(let iter=0;iter<300;iter++) for(let i=0;i<dim;i++){
  w[i]=Math.max(0,(rhs[i]-dot(G[i],w)+G[i][i]*w[i])/(G[i][i]+.02));
}
console.log("train pairs=4096 envelopes="+count+" coefficients="+w.map(x=>x.toFixed(6)).join(", "));
seed=319710;
let baseline=0,selected=0,better=0,same=0;
for(let p=0;p<1024;p++){
  const rows=pair();
  const cost=r=>dot(w,r.f)+.35*r.bias*r.bias;
  const best=rows.reduce((a,b)=>cost(a)<=cost(b)?a:b);
  baseline+=rows[0].loss;selected+=best.loss;
  if(best===rows[0])same++;else if(best.loss<rows[0].loss)better++;
}
console.log({holdoutPairs:1024,baseline:baseline/1024,selected:selected/1024,better,same,worse:1024-better-same});
if(!(selected < baseline)) process.exitCode=1;
