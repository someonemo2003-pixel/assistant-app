package com.myassistant.app.ui.universe

/**
 * Atlas' GLSL ES 3.00 program, ported from the approved prototype (colour B): real LOLA
 * relief moves the mesh, LROC reflectance gives the light and dark, and every shadow is a ray through the height map.
 */
internal object AtlasShaders {
    private const val BASE = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D dem;
uniform highp sampler2D soil;
uniform vec2 sizeDEM;
const float TAU=6.28318530718;
const float PI=3.14159265359;
const float radius=1737.4;
const float lift=1.95;
// The look was approved on the 11520 map. This keeps every filter the same size in km on the smaller ones.
#define FINER log2(sizeDEM.x/11520.)
"""

    const val VERTEX = BASE + """uniform vec2 grid,clip,shift;
uniform mat3 rot;
out vec2 uv;
out vec3 pBody;
out vec3 east;
void main(){
 int x=gl_VertexID%int(grid.x+1.),y=gl_VertexID/int(grid.x+1.);
 uv=vec2(x,y)/grid;
 float lon=(fract(uv.x)-.5)*TAU,lat=(.5-uv.y)*PI;
 float a=sin(lon),b=cos(lon),c=cos(lat);
 vec3 p=vec3(a*c,sin(lat),b*c);
 east=vec3(b,0.,-a);
 // Keep real relief on the face. The last few pixels use low-frequency relief
 // at a reduced scale so craters are not exaggerated against the sky.
 float facing=abs((rot*p).z);
 float elev=textureLod(dem,uv,0.).r;
 if(facing<.205){
  float rim=textureLod(dem,uv,4.3+FINER).r*.115;
  elev=mix(rim,elev,smoothstep(.065,.205,facing));
 }
 pBody=p*(1.+elev*lift/radius);
 vec3 q=rot*pBody;
 gl_Position=vec4(q.xy*clip+shift,-q.z*.84,1.);
}
"""

    const val FRAGMENT = BASE + """in vec2 uv;
in vec3 pBody,east;
uniform mat3 rot;
uniform vec3 sun;
uniform float full;
uniform float pixelRadius;
uniform float shadowQuality;
uniform float bright;
out vec4 result;
vec4 premul(vec3 rgb,float z){
 float a=smoothstep(0.,1.22,.5*pixelRadius*z*z);
 return vec4(min(rgb*bright,vec3(1.))*a,a);
}
// Evaluate the tangent-space normal map only where sampled. Mips in the
// heightfield provide the same angular bandwidth for both partial derivatives.
vec3 surface(vec3 p,vec3 e,vec3 n,float lod){
 float l=max(0.,lod-.36);
 float stride=exp2(l*.66);
 vec2 dx=vec2(stride/sizeDEM.x,0.), dy=dx.yx*2.;
 float a=textureLod(dem,uv+dx,l).r-textureLod(dem,uv-dx,l).r;
 float b=textureLod(dem,uv-dy,l).r-textureLod(dem,uv+dy,l).r;
 float km=radius*TAU/sizeDEM.x;
 return normalize(p-(a*e/max(length(p.xz),.028)+b*n)*(lift/(2.*km*stride)));
}
// Ray from the actual DEM sample towards the sun, including spherical curvature.
// Samples test terrain height, never the brightness of a colour map.
float visibility(vec3 p,vec3 e,vec3 n,float h,float mu,float lod){
 if(mu>.56)return 1.;
 if(mu<-.19)return 0.;
 vec3 L=transpose(rot)*sun;
 vec2 dir=vec2(dot(e,L),dot(n,L));
 float c=max(length(p.xz),.00001);
 float r=radius+h;
 float t=.65*exp2(lod-FINER),vis=1.;
 // For short, low-latitude rays the quadratic arc is accurate to a fraction
 // of a DEM sample. Fall back to the geodesic path on longer arcs.
 if(shadowQuality<.5 && c>.38){
  float slope=p.y/c;
  for(int i=0;i<22;i++){
   float k=t/(r+t*mu);
   vec2 ds=vec2(dir.x/c*(1.+k*dir.y*slope)/TAU,(-dir.y+.5*k*dir.x*dir.x*slope)/PI)*k;
   float gap=h+t*mu+.5*t*k*(1.-mu*mu)-textureLod(dem,uv+ds,lod).r*lift;
   vis=min(vis,smoothstep(-.15-.005*t,.016+.005*t,gap));
   if(vis<.005||t>380.||gap>13.)break;
   t+=max(max(.79,t*.42),gap*1.25);
  }
  return vis;
 }
 for(int i=0;i<36;i++){
   float along=r+t*mu;
   float horizontal=along*c-t*dir.y*p.y;
   float yy=along*p.y+t*dir.y*c;
   float xx=t*dir.x;
   float projected=sqrt(horizontal*horizontal+xx*xx);
   float dl=(abs(xx)<horizontal*.18)?xx/horizontal:atan(xx,horizontal);
   float da=shadowQuality>.5?atan(yy*c-projected*p.y,projected*c+yy*p.y):(yy*c-projected*p.y)/max(along,1.);
   float z=sqrt(r*r+t*(2.*r*mu+t))-radius;
   float gap=z-textureLod(dem,uv+vec2(dl/TAU,-da/PI),lod).r*lift;
   vis=min(vis,smoothstep(-.15-.005*t,.016+.005*t,gap));
   if(vis<.005||z>21.||t>430.)break;
   t+=max(.79, t*mix(.42,.185,shadowQuality));
 }
 return vis;
}
void main(){
 vec3 p=normalize(pBody);
 vec3 e=normalize(east),n=cross(p,e);
 float footprint=max(length(dFdx(p)),length(dFdy(p)))*sizeDEM.x/TAU;
 float filterLOD=log2(max(.001,footprint));
 float lod=clamp(filterLOD-.45,0.,3.8+FINER);
 float s=textureLod(soil,uv,max(0.,filterLOD+log2(4096./sizeDEM.x))).r;
 vec3 center=rot*p;
 float mu=dot(center,sun);
 if(mu<-.195){result=premul(vec3(.089,.099,.12)*(.38+.54*s)*(.5+.50*max(0.,center.z)),center.z);return;}
 float edge=1.-smoothstep(.04,.19,center.z);
 vec3 N=surface(p,e,n,filterLOD);
 vec3 normal=rot*normalize(mix(N,p,edge*.94));
 float slope=length(p-N);
 float height=textureLod(dem,uv,lod).r;
 float inc=max(0.,dot(normal,sun));
 float vis=inc>0.?visibility(p,e,n,height*lift,mu,lod):0.;
 vis=mix(vis,smoothstep(-.015,.055,mu),edge*.95);
 // At opposition most cast shadows are hidden from the observer.
 float opp=smoothstep(.91,1.,full)*smoothstep(-.08,.045,mu);
 opp=mix(opp,1.,edge*smoothstep(.991,.999,full));
 inc=max(inc,edge*opp*.065);
 vis=mix(vis,1.,.97*opp);
 inc=mix(inc,max(.001,mu),.8*opp*(1.-smoothstep(.025,.25,center.z)));
 float emission=max(.035,normal.z);
 float ls=2.*inc/max(.04,inc+emission);
 float scatter=mix(pow(max(0.,ls),.65),sqrt(inc),.38);
 // Compress only the high-angle backscatter. No contrast change on the terminator.
 float shoulder=max(0.,scatter-1.);
 scatter-=.69*shoulder*smoothstep(.25,.78,mu);
 float sunlit=mix(scatter,.80+.20*sqrt(max(0.,center.z)),.59*opp)*pow(vis,.79);
 // The bright ejecta around Tycho, tangent frame at 43.31S 11.36W.
 vec3 ty=normalize(vec3(-.14335,-.68594,.71345));
 if(dot(p,ty)>.76){vec3 te=normalize(vec3(ty.z,0.,-ty.x));
 float dist=length(ty-p), az=atan(dot(p,cross(ty,te)),dot(p,te));
 float fan=sin(az*13.+1.58*sin(az*7.)+.18*sin(dist*22.+az*3.))*.5+.5;
 float fan2=sin(az*41.+.32*sin(az*23.))*.5+.5;
 float rays=(pow(fan,19.)*.55+pow(fan2,31.)*.29)*smoothstep(.024,.13,dist)*(1.-smoothstep(.1,.69,dist));
 s+=rays*(.042+.063*s)*(.6+.4*sin(az*6.+dist*13.));
 // Regolith palette built from a scalar reflectance index and relief, no baked shadow.
 }
 // Intrinsic reflectance variation from local and broad WAC measurements.
 float mare=1.-smoothstep(.16,.58,s);
 float detail=0.;
 if(mu>.12){
   float broad=textureLod(soil,uv,4.35).r;
   float regional=textureLod(soil,uv,2.25).r;
   detail=clamp(.22*(s-regional)+.10*(s-broad),-.049,.052)*smoothstep(.12,.5,mu);
 }
 float variation=clamp(.0095*height,-.033,.032);
 float albedo=.405+.487*s+detail*(.52+.94*mare)+variation*(1.-.3*mare);
 vec3 tint=mix(vec3(1.,.961,.898),vec3(.994,.965,.928),mare);
 tint*=vec3(1.037,1.006,.945); // colour B
 float dust=.017*(slope-.14);
 float day=(albedo+dust)*sunlit*(1.08-.027*full);
 float knee=max(0.,day-.695);
 float level=day-knee+.29*(1.-exp(-3.36*knee));
 vec3 earth=vec3(.089,.099,.12)*albedo*(.5+.50*max(0.,normal.z));
 result=premul(mix(earth,tint*level,smoothstep(0.,.077,level)),center.z);
}
"""

    /** AGSL: the same colours on a plain sphere, for small places and while the real surface loads or if it fails. */
    const val LITE = """// Atlas B. Bind atlasMap with setInputBuffer, LINEAR, REPEAT X / CLAMP Y.
// Opaque data RGB = scalar WAC, east slope, north slope. No baked lighting.
uniform float2 center;
uniform float radius;
uniform float3x3 viewToBody;
uniform float3 sun;
uniform float bright;
uniform float rimGlow;
uniform float alpha;
uniform shader atlasMap;

float3 sampleAtlas(float2 uv) {
    // The bitmap's repeat sampler interpolates across texels 1023 and 0.
    return float3(atlasMap.eval(float2(fract(uv.x) * 1024.0,
                                       clamp(uv.y * 512.0, 0.5, 511.5))).rgb);
}

half4 main(float2 fc) {
    float2 q = (fc - center) / max(radius, 0.001);
    q.y = -q.y;
    float rr = dot(q,q);
    if (rr >= 1.0 || radius <= 0.0 || alpha <= 0.0) return half4(0.0);
    float z = sqrt(max(0.0, 1.0 - rr));
    float cover = smoothstep(0.0, 1.22, 0.5 * radius * z * z);
    float3 v = float3(q,z);
    float3 p = normalize(viewToBody * v);
    float c = length(p.xz);
    float lon = c > 0.00001 ? atan(p.x,p.z) : 0.0;
    float2 uv = float2(0.5 + lon * 0.15915494309,
                       0.5 - asin(clamp(p.y,-1.0,1.0)) * 0.31830988618);
    float3 data;
    if (radius < 120.0) {
        // Four taps on the small surfaces to temper shimmer during rotation.
        float2 d = 0.043 / max(radius, 1.0) / float2(max(c,0.28),1.0);
        float2 a = d * float2(1.0,0.42);
        float2 b = d * float2(-0.42,1.0);
        data = 0.25 * (sampleAtlas(uv+a) + sampleAtlas(uv-a)
                     + sampleAtlas(uv+b) + sampleAtlas(uv-b));
    } else {
        data = sampleAtlas(uv);
    }
    float s = data.r;
    float mare = 1.0 - smoothstep(0.16,0.58,s);
    float albedo = 0.405 + 0.487*s;
    float3 tint = mix(float3(1.0,0.961,0.898),float3(0.994,0.965,0.928),mare)
                * float3(1.037,1.006,0.945);

    // Fixed view-space sun. Match the B viewer's small opposition bias.
    float full = max(0.0,sun.z);
    float3 L = normalize(sun + float3(0.0,0.045*max(0.0,(full-0.963)/0.037),0.0));
    float mu = dot(v,L);
    float3 e = float3(p.z,0.0,-p.x) / max(c,0.00001);
    float3 n = cross(p,e);
    float2 slope = (data.gb * 255.0 - 128.0) * (1.95/640.0);
    float edge = 1.0 - smoothstep(0.04,0.19,z);
    float3 N = normalize(p - (e*slope.x+n*slope.y)*(1.0-0.94*edge));
    float inc = max(0.0,dot(N,viewToBody*L));
    float emission = max(0.035,dot(N,viewToBody*float3(0.0,0.0,1.0)));
    float opp = smoothstep(0.91,1.0,full)*smoothstep(-0.08,0.045,mu);
    opp = mix(opp,1.0,edge*smoothstep(0.991,0.999,full));
    inc = max(inc,edge*opp*0.065);
    inc = mix(inc,max(0.001,mu),0.8*opp*(1.0-smoothstep(0.025,0.25,z)));
    // Suppress undersampled slopes at opposition, especially near the polar limb.
    float grazing = opp * (1.0 - smoothstep(0.15,0.34,z));
    inc = mix(inc,max(0.01,mu),0.82*grazing);
    emission = mix(emission,max(0.035,z),0.82*grazing);
    float scatter = mix(pow(2.0*inc/max(0.04,inc+emission),0.65),sqrt(inc),0.38);
    scatter -= 0.69 * max(0.0,scatter-1.0) * smoothstep(0.25,0.78,mu);
    // Local slope shading only. Cast-shadow rays belong to the full mesh.
    float vis = mix(smoothstep(-0.042,0.058,mu),1.0,0.97*opp);
    float light = mix(scatter,0.80+0.20*sqrt(z),0.59*opp)*vis;
    float day = (albedo+0.017*(length(p-N)-0.14))*light*(1.08-0.027*full);
    float knee = max(0.0,day-0.695);
    float level = day-knee+0.29*(1.0-exp(-3.36*knee));
    float3 earth = float3(0.089,0.099,0.12)*albedo*(0.5+0.5*z);
    float3 rgb = mix(earth,tint*level,smoothstep(0.0,0.077,level));
    rgb += float3(0.87,0.86,0.84)*(0.2*rimGlow*edge);
    float opacity = cover*clamp(alpha,0.0,1.0);
    return half4(half3(clamp(rgb*bright,0.0,1.0)*opacity),half(opacity));
}
"""
}
