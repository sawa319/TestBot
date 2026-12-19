// mtinject — bộ inject touch qua /dev/uinput, đọc lệnh ASCII trên stdin.
// Lệnh: "d X Y" down, "m X Y" move, "u" up, "t X Y" tap, "q" quit.
// Build thành libmtinject.so để APK đóng gói, chạy lại bằng root từ /data/local/tmp.
#include <linux/uinput.h>
#include <linux/input.h>
#include <sys/ioctl.h>
#include <fcntl.h>
#include <unistd.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int fd = -1;
static int W = 960, H = 540;
static int slot_down = 0;

static void emit(int type, int code, int val) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type; ev.code = code; ev.value = val;
    if (write(fd, &ev, sizeof(ev)) < 0) { /* bỏ qua */ }
}
static void syn(void) { emit(EV_SYN, SYN_REPORT, 0); }

static int clampi(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

static int create_device(void) {
    fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) return -1;

    ioctl(fd, UI_SET_EVBIT, EV_SYN);
    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_EVBIT, EV_ABS);
    ioctl(fd, UI_SET_KEYBIT, BTN_TOUCH);
    ioctl(fd, UI_SET_PROPBIT, INPUT_PROP_DIRECT);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_SLOT);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_TRACKING_ID);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_POSITION_X);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_POSITION_Y);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_PRESSURE);

    struct uinput_user_dev ud;
    memset(&ud, 0, sizeof(ud));
    snprintf(ud.name, UINPUT_MAX_NAME_SIZE, "venice-touch");
    ud.id.bustype = BUS_VIRTUAL;
    ud.id.vendor  = 0x1;
    ud.id.product = 0x1;
    ud.id.version = 1;
    ud.absmin[ABS_MT_POSITION_X] = 0;   ud.absmax[ABS_MT_POSITION_X] = W - 1;
    ud.absmin[ABS_MT_POSITION_Y] = 0;   ud.absmax[ABS_MT_POSITION_Y] = H - 1;
    ud.absmin[ABS_MT_PRESSURE]   = 0;   ud.absmax[ABS_MT_PRESSURE]   = 255;
    ud.absfuzz[ABS_MT_POSITION_X] = 0;  ud.absfuzz[ABS_MT_POSITION_Y] = 0;

    if (write(fd, &ud, sizeof(ud)) < 0) return -1;
    if (ioctl(fd, UI_DEV_CREATE) < 0) return -1;
    usleep(300000);
    return 0;
}

static void touch_down(int x, int y) {
    x = clampi(x, 0, W - 1); y = clampi(y, 0, H - 1);
    emit(EV_ABS, ABS_MT_SLOT, 0);
    emit(EV_ABS, ABS_MT_TRACKING_ID, 1);
    emit(EV_ABS, ABS_MT_POSITION_X, x);
    emit(EV_ABS, ABS_MT_POSITION_Y, y);
    emit(EV_ABS, ABS_MT_PRESSURE, 90);
    emit(EV_KEY, BTN_TOUCH, 1);
    syn();
    slot_down = 1;
}

static void touch_move(int x, int y) {
    if (!slot_down) return;
    x = clampi(x, 0, W - 1); y = clampi(y, 0, H - 1);
    emit(EV_ABS, ABS_MT_SLOT, 0);
    emit(EV_ABS, ABS_MT_POSITION_X, x);
    emit(EV_ABS, ABS_MT_POSITION_Y, y);
    syn();
}

static void touch_up(void) {
    if (!slot_down) return;
    emit(EV_ABS, ABS_MT_SLOT, 0);
    emit(EV_ABS, ABS_MT_TRACKING_ID, -1);
    emit(EV_KEY, BTN_TOUCH, 0);
    syn();
    slot_down = 0;
}

int main(int argc, char **argv) {
    if (argc >= 3) { W = atoi(argv[1]); H = atoi(argv[2]); }
    if (create_device() != 0) { fprintf(stderr, "uinput_fail\n"); return 2; }
    fprintf(stdout, "ready %d %d\n", W, H);
    fflush(stdout);

    char line[128];
    setvbuf(stdin, NULL, _IONBF, 0);
    while (fgets(line, sizeof(line), stdin)) {
        char c = line[0];
        int x = 0, y = 0;
        if (c == 'd' || c == 'm' || c == 't') {
            if (sscanf(line + 1, "%d %d", &x, &y) != 2) continue;
            if (c == 'd') touch_down(x, y);
            else if (c == 'm') touch_move(x, y);
            else { touch_down(x, y); usleep(55000); touch_up(); }
        } else if (c == 'u') {
            touch_up();
        } else if (c == 'q') {
            break;
        }
    }
    touch_up();
    ioctl(fd, UI_DEV_DESTROY);
    close(fd);
    return 0;
}