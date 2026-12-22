// SPDX-License-Identifier: MIT
// Freestanding iOS ARM64. Draw a moving triangular landscape with GLSL ES 3.
typedef unsigned U;
extern U glCreateShader(U),glCreateProgram(void),glGetError(void);
extern void glShaderSource(U,int,const char *const*,const int*),glCompileShader(U);
extern void glAttachShader(U,U),glLinkProgram(U),glUseProgram(U);
extern void glGenTextures(int,U*),glBindTexture(U,U),glTexParameteri(U,U,int);
extern void glTexImage2D(U,int,int,int,int,int,U,U,const void*);
extern int glGetUniformLocation(U,const char*);
extern void glUniform1f(int,float),glUniform1i(int,int),glViewport(int,int,int,int);
extern void glClearColor(float,float,float,float),glClear(U),glDrawArrays(U,int,int),glFlush(void);

static const char vertex[]=
"#version 300 es\n"
"uniform float phase; out vec2 uv; out vec3 bary; flat out int sky;"
"void main(){"
" int i=gl_VertexID%3; sky=gl_VertexID/3;"
" bary=vec3(i==0?1.:0.,i==1?1.:0.,i==2?1.:0.);"
" vec2 p=i==0?vec2(-.84,-.63):i==1?vec2(.84,-.63):vec2(0.,.83);"
" uv=(p+vec2(.84,.63))/vec2(1.68,1.46);"
" float a=.12*sin(phase); p=mat2(cos(a),sin(a),-sin(a),cos(a))*p;"
" if(sky==1){uv=vec2(i==1?2.:0.,i==2?2.:0.);p=2.*uv-1.;}"
" gl_Position=vec4(p,0.,1.);}";
static const char fragment[]=
"#version 300 es\nprecision highp float;\n"
"in vec2 uv; in vec3 bary; flat in int sky; out vec4 pixel;"
"uniform sampler2D landscape; uniform float phase;"
"void main(){"
" vec3 c=texture(landscape,uv).rgb;"
" float edge=min(min(bary.x,bary.y),bary.z);"
" c=mix(vec3(.85,1.,.98),c,smoothstep(.002,.009,edge));"
" if(sky==1){"
" float r=length(uv-.5);"
" c=vec3(.024,.043,.095)+vec3(.10,.19,.23)*exp(-6.*r);"
" float ring=abs(r-.447-.009*sin(phase));"
" c+=vec3(.11,.29,.30)*(1.-smoothstep(.0005,.0025,ring));"
" vec2 d=uv-.5-.447*vec2(cos(phase),sin(phase));"
" c+=vec3(.45,1.,.85)*(1.-smoothstep(.009,.014,length(d)));}"
" pixel=vec4(c,1.);}";
static unsigned char pixels[128][128][4];
static void paint(void){
    for(int y=0;y<128;y++) for(int x=0;x<128;x++){
        int dx=x-64,dy=y-52;
        int r=255-2*y,g=113-y/2,b=94+y;
        if(dx*dx+dy*dy<17*17){r=255;g=232;b=147;}
        int peak=42-(x>37?x-37:37-x)/2;
        if(y<peak || y<38-(x>86?x-86:86-x)){r=83;g=47;b=132;}
        if(y<28-(x>54?x-54:54-x)/2 || y<34-(x>100?x-100:100-x)/2){r=22;g=28;b=71;}
        if(y<15){r=32;g=76+y*3;b=124+y*4;
            if(dx*dx<5*y && (y%3)==1){r=255;g=153;b=109;}}
        if(y>67 && (x*89+y*47+x*y)%179==1){r=240;g=255;b=255;}
        unsigned char *p=pixels[y][x];p[0]=r;p[1]=g;p[2]=b;p[3]=255;
    }
}
static U shader(U type,const char *s){
    U id=glCreateShader(type);
    glShaderSource(id,1,&s,0);
    glCompileShader(id);
    return id;
}
int main(void){
    U program=glCreateProgram();
    glAttachShader(program,shader(0x8b31,vertex));
    glAttachShader(program,shader(0x8b30,fragment));
    glLinkProgram(program);
    glUseProgram(program);
    U tex;
    glGenTextures(1,&tex);
    glBindTexture(0xde1,tex);
    glTexParameteri(0xde1,0x2801,0x2601);
    glTexParameteri(0xde1,0x2800,0x2601);
    paint();
    glTexImage2D(0xde1,0,0x1908,128,128,0,0x1908,0x1401,pixels);
    glUniform1i(glGetUniformLocation(program,"landscape"),0);
    int angle=glGetUniformLocation(program,"phase");
    glViewport(0,0,512,512);
    glClearColor(.02f,.04f,.08f,1);
    for(int i=0;i<72;i++){
        glClear(0x4000);
        glUniform1f(angle,i*(6.2831853f/71));
        glDrawArrays(4,3,3);
        glDrawArrays(4,0,3);
        glFlush();
        if(glGetError()) return 1;
    }
    return 100;
}
