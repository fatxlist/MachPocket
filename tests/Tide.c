// SPDX-License-Identifier: MIT
// A tiny interactive iOS ARM64 program for MachPocket's EGL relay.
typedef unsigned U;
extern U glCreateShader(U),glCreateProgram(void),glGetError(void);
extern void glShaderSource(U,int,const char *const*,const int*),glCompileShader(U);
extern void glAttachShader(U,U),glLinkProgram(U),glUseProgram(U);
extern int glGetUniformLocation(U,const char*);
extern void glUniform1f(int,float),glViewport(int,int,int,int),glFlush(void);
extern void glGenBuffers(int,U*),glBindBuffer(U,U),glBufferData(U,long,const void*,U);
extern void glVertexAttribPointer(U,int,U,unsigned char,int,const void*);
extern void glEnableVertexAttribArray(U),glDrawElements(U,int,U,const void*);
extern double CACurrentMediaTime(void);
// MachPocket extension. Returns -1 on Stop, 0 when released, 1 while held.
extern int MPPollTouch(int*,int*);

static const char vertex[]=
"#version 300 es\nlayout(location=0) in vec2 position; out vec2 uv;"
"void main(){uv=position*.5+.5;gl_Position=vec4(position,0.,1.);}";
static const char fragment[]=
"#version 300 es\nprecision highp float; in vec2 uv; out vec4 pixel;"
"uniform float t,px,py,held;"
"float glow(float d,float w){return w/(abs(d)+w);}"
"void main(){"
"vec2 center=vec2(px,py)+vec2(.055*sin(t*.9),.035*cos(1.7*t))*(1.-held);"
"vec2 p=uv-center; float beat=sin(t*3.);"
"vec3 c=mix(vec3(.006,.015,.075),vec3(.016,.14,.245),uv.y*uv.y);"
"vec3 ice=vec3(.12,.96,.93),rose=vec3(1.,.28,.66);"
"vec3 hue=mix(ice,rose,.35+.35*sin(t*.7)+held*.25);"
"vec2 cell=uv*17.+vec2(.3*sin(uv.y*8.+t),-.65*t);"
"float seed=fract(sin(dot(floor(cell),vec2(23.1,18.3)))*1234.5);"
"float dust=length(fract(cell)-vec2(.25+.5*seed,.2+.6*seed));"
"c+=ice*(1.-smoothstep(.0,.038,dust))*seed*seed*.72;"
"c+=hue*.12*glow(length(p),.18);"
"float y=-p.y; float w=.21+.022*beat;"
"for(int i=-4;i<=4;i++){"
" float k=float(i),end=.38-.011*k*k+.023*cos(k*8.+t*2.);"
" float x=k*w*.195+(.012+.048*y)*sin(24.*y-t*3.+k)+.05*sin(y*8.-t)*y;"
" float f=smoothstep(-.02,.04,y)*(1.-smoothstep(end-.1,end,y));"
" c+=mix(hue,rose,.4+.4*sin(k))*f*.58*glow(x-p.x,.002+.0015*cos(30.*y+k));}"
"float edge=.012*sin(56.*p.x+t*2.);"
"vec2 q=vec2(p.x/w,(p.y-edge)/(.19-.015*beat));"
"float d=length(q); float mask=smoothstep(-.04,.02,q.y);"
"float rim=glow(d-1.,.035)*mask;"
"float ribs=pow(.5+.5*cos(q.x*19./max(.4,1.-q.y*.5)),5.);"
"float fill=(1.-smoothstep(.95,1.,d))*mask;"
"c+=hue*(rim*.96+fill*(.19+.23*ribs+.25*d));"
"c+=rose*glow(q.y,.06)*(1.-smoothstep(.95,1.1,abs(q.x)));"
"c+=vec3(.83,.97,1.)*.74*glow(length(q-vec2(-.34,.66)),.09)*fill;"
"c+=ice*.34*held*glow(length(p)-.28-.025*beat,.003);"
"pixel=vec4(c,1.);}";
static U shader(U kind,const char *s){
    U id=glCreateShader(kind);
    glShaderSource(id,1,&s,0);
    glCompileShader(id);
    return id;
}
int main(void){
    U p=glCreateProgram();
    glAttachShader(p,shader(0x8b31,vertex));
    glAttachShader(p,shader(0x8b30,fragment));
    glLinkProgram(p);
    glUseProgram(p);
    const float quad[]={-1,-1,1,-1,1,1,-1,1};
    const unsigned short tris[]={0,1,2,0,2,3};
    U buffers[2];
    glGenBuffers(2,buffers);
    glBindBuffer(0x8892,buffers[0]);
    glBufferData(0x8892,sizeof quad,quad,0x88e4);
    glVertexAttribPointer(0,2,0x1406,0,8,0);
    glEnableVertexAttribArray(0);
    glBindBuffer(0x8893,buffers[1]);
    glBufferData(0x8893,sizeof tris,tris,0x88e4);
    glViewport(0,0,512,512);
    int time=glGetUniformLocation(p,"t"),ux=glGetUniformLocation(p,"px");
    int uy=glGetUniformLocation(p,"py"),active=glGetUniformLocation(p,"held");
    float x=.5f,y=.58f;
    double start=CACurrentMediaTime();
    for(;;){
        int a=0,b=0,down=MPPollTouch(&a,&b);
        if(down<0) return 110;
        if(down){x=a/512.f;y=1.f-b/512.f;}
        glUniform1f(time,(float)(CACurrentMediaTime()-start));
        glUniform1f(ux,x);
        glUniform1f(uy,y);
        glUniform1f(active,(float)down);
        glDrawElements(4,6,0x1403,0);
        glFlush();
        if(glGetError()) return 1;
    }
}
