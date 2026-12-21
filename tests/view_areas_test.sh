#!/bin/bash
# The CarPlay hook's view areas (CLUSTERMAP_CARPLAY_VIEW_AREAS=1) on the host:
# the functions are taken from libaltscreen111_gen2.c as they are and run with
# a fake CoreFoundation, clock and command channel.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/thirdparty/mhi2_altscreen_carplay/libaltscreen111_gen2.c"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
for f in load_safearea_config set_adjacent_views add_reference_viewarea command_update_view gen2_process_view_areas; do
    sed -n "/^static [A-Za-z]* $f(/,/^}/p" "$SRC" > "$T/$f.inc"
    [ -s "$T/$f.inc" ] || { echo "FAIL: $f not found in the hook"; exit 1; }
done
cat > "$T/t.c" <<'C'
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include <stdarg.h>
#include <fcntl.h>
#include <unistd.h>
#include <pthread.h>
typedef struct D { struct { const char *k; long v; struct D *d; } e[16]; int n; struct D *a[8]; int an; } D;
typedef D *CFMutableDictionaryRef, *CFMutableArrayRef; typedef const char *CFStringRef; typedef const void *CFTypeRef;
static D pool[1024]; static int np;
static D *dict_new(void){ D *d; if(np>=1024) exit(3); d=&pool[np++]; memset(d,0,sizeof *d); return d; }
static void set_i64(D *d,const char *k,int64_t v){ d->e[d->n].k=k; d->e[d->n++].v=(long)v; }
static void set_false(D *d,const char *k){ set_i64(d,k,0); }
static CFStringRef s_cf(const char *s){ return s; }
static void p_CFRelease(const void *p){ (void)p; }
static void p_CFDictionarySetValue(D *d,const char *k,const void *v){ d->e[d->n].k=k; d->e[d->n++].d=(D*)v; }
static void set_str(D *d,const char *k,const char *v){ (void)v; set_i64(d,k,0); }
static int no_numbers;
/* a number out of a dictionary: an object whose one entry "n" is the value */
static CFTypeRef p_CFDictionaryGetValue(D *d,const char *k){ int i; D *n; if(no_numbers) return NULL;
    for(i=0;i<d->n;i++) if(!strcmp(d->e[i].k,k)){ n=dict_new(); set_i64(n,"n",d->e[i].v); return n; } return NULL; }
static const char *g_alt_uuid="u";
static void p_CFArrayAppendValue(D *a,const void *v){ a->a[a->an++]=(D*)v; }
static D *p_CFArrayCreateMutable(void *a,long n,const void *c){ (void)a;(void)n;(void)c; return dict_new(); }
static const void *p_array_callbacks;
static int g_width=1010, g_height=376;
static const char *g_safearea_config_path, *g_recenter_marker, *g_viewareas_config_path, *g_view_state_path;
static volatile int g2_recenter_areas=1, g2_view_areas=0;
#define G2_VIEW_AREAS_MAX 3
static char g2_view_names[G2_VIEW_AREAS_MAX][16];
static pthread_mutex_t g2_core_lock=PTHREAD_MUTEX_INITIALIZER;
static struct { unsigned shown_ack; } g2_control;
static uint64_t now_ms=1000; static uint64_t monotonic_ms(void){ return now_ms; }
static int sent_n, sent_last=-1;
static D *sub(D *d,const char *k); static long num(D *d,const char *k);
static D *sent_params;
static void gen2_dispatch_diag_command(const char *n,D *d){ if(!strcmp(n,"updateViewArea")){ sent_n++; sent_params=sub(d,"params"); sent_last=(int)num(sent_params,"viewAreaIndex"); } }
static void logf_u2(const char *f,...){ (void)f; }
#include "load_safearea_config.inc"
#include "set_adjacent_views.inc"
#include "add_reference_viewarea.inc"
#include "command_update_view.inc"
#include "gen2_process_view_areas.inc"
static int bad;
#define CHECK(c) do{ if(!(c)){ printf("FAIL line %d: %s\n",__LINE__,#c); bad=1; } }while(0)
static void put(const char *p,const char *s){ FILE *f=fopen(p,"w"); if(!f) exit(2); fputs(s,f); fclose(f); }
static D *sub(D *d,const char *k){ int i; for(i=0;i<d->n;i++) if(!strcmp(d->e[i].k,k)) return d->e[i].d; return NULL; }
static long num(D *d,const char *k){ int i; for(i=0;i<d->n;i++) if(!strcmp(d->e[i].k,k)) return d->e[i].v; return -1; }
static D *alt; static D *areas(void){ np=0; alt=dict_new(); add_reference_viewarea(alt); return sub(alt,"viewAreas"); }
static int is(D *a,int i,long x,long y,long w,long h){ D *s=sub(a->a[i],"safeArea");
    return num(a->a[i],"widthPixels")==1010&&num(a->a[i],"heightPixels")==376&&num(a->a[i],"originXPixels")==0&&
           num(s,"originXPixels")==x&&num(s,"originYPixels")==y&&num(s,"widthPixels")==w&&num(s,"heightPixels")==h; }
/* adjacentViewAreas as a bit mask, -1 when it is not there */
static int adj(D *d){ D *a=sub(d,"adjacentViewAreas"); int i,m=0; if(!a) return -1; for(i=0;i<a->an;i++) m|=1<<num(a->a[i],"n"); return m; }
static void step(unsigned ms){ now_ms+=ms; gen2_process_view_areas(); }
int main(void){
    D *a;
    g_safearea_config_path="safe"; g_viewareas_config_path="views"; g_view_state_path="view"; g_recenter_marker="recenter";
    put("safe","x=365\ny=17\nw=280\nh=314\n");
    /* off: one area, nothing sent */
    a=areas(); CHECK(a&&a->an==1&&is(a,0,365,17,280,314)&&adj(alt)==-1&&adj(sub(command_update_view(0),"params"))==-1);
    g2_control.shown_ack=1; step(300); CHECK(sent_n==0);
    /* large and sport; the recenter pair gives way */
    put("recenter",""); put("views","large 37 17 936 314\nsport 255 17 490 314\n");
    a=areas(); CHECK(a->an==3&&is(a,0,365,17,280,314)&&is(a,1,37,17,936,314)&&is(a,2,255,17,490,314)&&num(alt,"initialViewArea")==0&&adj(alt)==6);
    /* no view known yet: the main area, once */
    step(300); CHECK(sent_n==1&&sent_last==0&&adj(sent_params)==6); step(300); CHECK(sent_n==1);
    put("view","large\n"); step(300); CHECK(sent_n==2&&sent_last==1&&adj(sent_params)==5);
    put("view","large\n"); step(100); step(300); CHECK(sent_n==2);
    put("view","sport"); step(300); CHECK(sent_n==3&&sent_last==2&&adj(sent_params)==3);
    put("view","classic\n"); step(300); CHECK(sent_n==4&&sent_last==0);
    put("view","nonsense\n"); step(300); CHECK(sent_n==4);
    /* never more than every 250 ms */
    put("view","large\n"); step(10); CHECK(sent_n==4); step(300); CHECK(sent_n==5&&sent_last==1);
    /* the cluster UI goes and comes back: sent again */
    g2_control.shown_ack=0; step(300); CHECK(sent_n==5);
    g2_control.shown_ack=1; step(300); CHECK(sent_n==6&&sent_last==1);
    /* no number to be had: the field is left out, never a short list */
    no_numbers=1; CHECK(adj(sub(command_update_view(1),"params"))==-1); no_numbers=0;
    /* bad lines: skipped, the good one counts */
    unlink("recenter"); put("views","large -1 0 100 100\nsport 900 0 200 376\njunk\nlarge 0 0 1010 376\n");
    a=areas(); CHECK(a->an==2&&is(a,1,0,0,1010,376)&&!strcmp(g2_view_names[1],"large"));
    put("views",""); a=areas(); CHECK(a->an==1&&g2_view_areas==0);
    puts(bad?"VIEW_AREAS_TEST_FAILED":"VIEW_AREAS_TEST_OK"); return bad;
}
C
cc -std=gnu99 -Wall -Wno-unused-function -fsanitize=address,undefined -I"$T" "$T/t.c" -o "$T/t" -lpthread
cd "$T" && ./t
