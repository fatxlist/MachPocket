// SPDX-License-Identifier: MIT
extern int puts(const char *);
int main(int argc, char **argv) {
    double zoom = argc > 1 && argv[1][0] >= '2' && argv[1][0] <= '9' ? argv[1][0]-'0' : 1;
    puts("ORBIT  /  Mandelbrot");
    for (int j=-10; j<=10; ++j) {
        char row[36];
        for (int i=-17; i<=17; ++i) {
            double a=i/(11.*zoom)-.72, b=j/(8.*zoom), x=0, y=0;
            int k=0;
            while (x*x+y*y<4 && k<32) {
                double next=x*x-y*y+a;
                y=2*x*y+b;
                x=next;
                ++k;
            }
            row[i+17]=" .:-=+*#@"[k/4];
        }
        row[35]=0;
        puts(row);
    }
    return 0;
}
