// SPDX-License-Identifier: MIT
// Drag, pinch and rotate two bundle textures. Only the balloon moves.
typedef unsigned U;
extern U glCreateShader(U),glCreateProgram(void),glGetError(void);
extern void glShaderSource(U,int,const char *const*,const int*),glCompileShader(U);
extern void glAttachShader(U,U),glLinkProgram(U),glUseProgram(U);
extern int glGetUniformLocation(U,const char*);
extern void glUniform1f(int,float),glUniform1i(int,int),glViewport(int,int,int,int),glFlush(void);
extern void glGenTextures(int,U*),glBindTexture(U,U),glActiveTexture(U),glTexParameteri(U,U,int);
extern void glDrawArrays(U,int,int);
extern double CACurrentMediaTime(void);
extern int MPPollTouches(int*,float*);
extern void MPTextureNamed(const char*);
static const char vertex[]=
"#version 300 es\nout vec2 uv;"
"void main(){int i=gl_VertexID;vec2 p=vec2(i==1?2.:0.,i==2?2.:0.);"
"uv=vec2(p.x,1.-p.y);gl_Position=vec4(p*2.-1.,0.,1.);}";
static const char fragment[]=
"#version 300 es\nprecision highp float; in vec2 uv; out vec4 pixel;"
"uniform sampler2D sky,balloon; uniform float x,y,a,b,aspect,t,held;"
"void main(){vec2 ratio=vec2(max(aspect,1.),max(1./aspect,1.));"
" vec3 c=texture(sky,(uv-.5)/ratio+.5).rgb;"
" vec2 d=(uv-vec2(x,y+.012*sin(t*1.8)*(1.-held)))*ratio;"
" vec2 q=mat2(a,-b,b,a)*d/(a*a+b*b)+.5;"
" if(all(greaterThanEqual(q,vec2(0.))) && all(lessThanEqual(q,vec2(1.)))){"
" vec4 s=texture(balloon,q); c=s.rgb+c*(1.-s.a);}"
" pixel=vec4(c,1.);}";
static U shader(U type,const char *src){
    U s=glCreateShader(type);
    glShaderSource(s,1,&src,0);glCompileShader(s);return s;
}
static void texture(U p,int unit,const char *sampler,const char *asset){
    U tex;glGenTextures(1,&tex);glActiveTexture(0x84c0+unit);
    glBindTexture(0xde1,tex);
    glTexParameteri(0xde1,0x2801,0x2601);glTexParameteri(0xde1,0x2800,0x2601);
    MPTextureNamed(asset);glUniform1i(glGetUniformLocation(p,sampler),unit);
}
static float clamp(float x){return x<.06f?.06f:x>.94f?.94f:x;}
int main(void){
    U p=glCreateProgram();
    glAttachShader(p,shader(0x8b31,vertex));glAttachShader(p,shader(0x8b30,fragment));
    glLinkProgram(p);glUseProgram(p);
    texture(p,0,"sky","Dusk.jpg");texture(p,1,"balloon","Balloon.png");
    int ux=glGetUniformLocation(p,"x"),uy=glGetUniformLocation(p,"y");
    int ua=glGetUniformLocation(p,"a"),ub=glGetUniformLocation(p,"b");
    int ut=glGetUniformLocation(p,"t"),ur=glGetUniformLocation(p,"aspect");
    int uh=glGetUniformLocation(p,"held");
    glViewport(0,0,512,512);
    float x=.45f,y=.37f,a=.39f,b=0,ox=0,oy=0,dx=0,dy=0,oldA=0,oldB=0;
    int prev=0;
    double start=CACurrentMediaTime();
    for(;;){
        int xy[4];float aspect;
        int n=MPPollTouches(xy,&aspect);
        if(n<0) return 120;
        if(n){
            float cx=n==2?(xy[0]+xy[2])/1024.f:xy[0]/512.f;
            float cy=n==2?(xy[1]+xy[3])/1024.f:xy[1]/512.f;
            if(n!=prev){ox=x-cx;oy=y-cy;}
            x=clamp(cx+ox);y=clamp(cy+oy);
            if(n==2){
                float vx=(xy[2]-xy[0])*aspect,vy=xy[3]-xy[1];
                if(prev!=2 || dx*dx+dy*dy<64){dx=vx;dy=vy;oldA=a;oldB=b;}
                float d=dx*dx+dy*dy;
                if(d>=64){
                    float re=(vx*dx+vy*dy)/d,im=(vy*dx-vx*dy)/d;
                    float na=oldA*re-oldB*im,nb=oldB*re+oldA*im;
                    float size=na*na+nb*nb;
                    if(size>.012f && size<1.21f){a=na;b=nb;}
                }
            }
        }
        prev=n;
        glUniform1f(ux,x);glUniform1f(uy,y);glUniform1f(ua,a);glUniform1f(ub,b);
        glUniform1f(ut,(float)(CACurrentMediaTime()-start));
        glUniform1f(ur,aspect);glUniform1f(uh,n?1:0);
        glDrawArrays(4,0,3);glFlush();if(glGetError()) return 1;
    }
}
