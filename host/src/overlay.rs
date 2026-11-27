use crate::config::Config;
use crate::esp;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use winapi::shared::minwindef::{BOOL, LPARAM, LRESULT, UINT, WPARAM};
use winapi::shared::windef::{HWND, POINT, RECT};
use winapi::um::libloaderapi::GetModuleHandleW;
use winapi::um::wingdi::{
    BitBlt, CreateCompatibleBitmap, CreateCompatibleDC, CreatePen, CreateSolidBrush, DeleteDC,
    DeleteObject, Rectangle, SelectObject, PS_SOLID, SRCCOPY,
};
use winapi::um::winuser::{
    ClientToScreen, CreateWindowExW, DefWindowProcW, DispatchMessageW, EnumWindows, FillRect,
    GetClientRect, GetDC, GetWindowTextW, PeekMessageW, RegisterClassW, ReleaseDC,
    SetLayeredWindowAttributes, SetWindowPos, ShowWindow, TranslateMessage, UpdateWindow, MSG,
    PM_REMOVE, SW_SHOW, WNDCLASSW, WS_EX_LAYERED, WS_EX_NOACTIVATE, WS_EX_TOOLWINDOW,
    WS_EX_TOPMOST, WS_EX_TRANSPARENT, WS_POPUP, HWND_TOPMOST, LWA_COLORKEY, SWP_NOACTIVATE,
};

static mut FOUND: HWND = std::ptr::null_mut();

fn to_wide(s: &str) -> Vec<u16> {
    s.encode_utf16().chain(std::iter::once(0)).collect()
}

fn rgb(r: u32, g: u32, b: u32) -> u32 {
    r | (g << 8) | (b << 16)
}

unsafe extern "system" fn enum_cb(hwnd: HWND, _: LPARAM) -> BOOL {
    let mut buf = [0u16; 256];
    let n = GetWindowTextW(hwnd, buf.as_mut_ptr(), 256);
    if n > 0 {
        let s = String::from_utf16_lossy(&buf[..n as usize]);
        if s.contains("BlueStacks") {
            FOUND = hwnd;
            return 0;
        }
    }
    1
}

unsafe fn find_bluestacks() -> Option<HWND> {
    FOUND = std::ptr::null_mut();
    EnumWindows(Some(enum_cb), 0);
    if FOUND.is_null() {
        None
    } else {
        Some(FOUND)
    }
}

unsafe extern "system" fn wndproc(hwnd: HWND, msg: UINT, wp: WPARAM, lp: LPARAM) -> LRESULT {
    DefWindowProcW(hwnd, msg, wp, lp)
}

unsafe fn paint(hwnd: HWND, boxes: &Arc<Mutex<Vec<esp::Box>>>, cfg: &Config) {
    let mut r: RECT = std::mem::zeroed();
    GetClientRect(hwnd, &mut r);
    let w = r.right;
    let h = r.bottom;
    if w <= 0 || h <= 0 {
        return;
    }

    let hdc = GetDC(hwnd);
    let mem = CreateCompatibleDC(hdc);
    let bmp = CreateCompatibleBitmap(hdc, w, h);
    let old = SelectObject(mem, bmp as _);

    let black = CreateSolidBrush(0);
    FillRect(mem, &r, black);
    DeleteObject(black as _);

    let pen = CreatePen(PS_SOLID as i32, 2, rgb(0, 255, 0));
    let oldpen = SelectObject(mem, pen as _);

    let sx = w as f32 / cfg.guest_width as f32;
    let sy = h as f32 / cfg.guest_height as f32;

    let list = boxes.lock().unwrap();
    for b in list.iter() {
        let l = (b.x * sx) as i32;
        let t = (b.y * sy) as i32;
        let rr = ((b.x + b.w) * sx) as i32;
        let bb = ((b.y + b.h) * sy) as i32;
        Rectangle(mem, l, t, rr, bb);
    }

    SelectObject(mem, oldpen);
    DeleteObject(pen as _);
    BitBlt(hdc, 0, 0, w, h, mem, 0, 0, SRCCOPY);

    SelectObject(mem, old);
    DeleteObject(bmp as _);
    DeleteDC(mem);
    ReleaseDC(hwnd, hdc);
}

pub fn run(boxes: Arc<Mutex<Vec<esp::Box>>>, cfg: Config) {
    unsafe {
        let hinst = GetModuleHandleW(std::ptr::null());
        let class = to_wide("S2Overlay");
        let mut wc: WNDCLASSW = std::mem::zeroed();
        wc.lpfnWndProc = Some(wndproc);
        wc.hInstance = hinst;
        wc.lpszClassName = class.as_ptr();
        RegisterClassW(&wc);

        let title = to_wide("s2overlay");
        let hwnd = CreateWindowExW(
            WS_EX_LAYERED
                | WS_EX_TRANSPARENT
                | WS_EX_TOPMOST
                | WS_EX_TOOLWINDOW
                | WS_EX_NOACTIVATE,
            class.as_ptr(),
            title.as_ptr(),
            WS_POPUP,
            0,
            0,
            100,
            100,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
            hinst,
            std::ptr::null_mut(),
        );
        SetLayeredWindowAttributes(hwnd, 0, 0, LWA_COLORKEY);
        ShowWindow(hwnd, SW_SHOW);

        loop {
            if let Some(bs) = find_bluestacks() {
                let mut r: RECT = std::mem::zeroed();
                GetClientRect(bs, &mut r);
                let mut pt = POINT { x: 0, y: 0 };
                ClientToScreen(bs, &mut pt);
                SetWindowPos(
                    hwnd,
                    HWND_TOPMOST,
                    pt.x,
                    pt.y,
                    r.right,
                    r.bottom,
                    SWP_NOACTIVATE,
                );
            }

            let mut msg: MSG = std::mem::zeroed();
            while PeekMessageW(&mut msg, std::ptr::null_mut(), 0, 0, PM_REMOVE) != 0 {
                TranslateMessage(&msg);
                DispatchMessageW(&msg);
            }

            paint(hwnd, &boxes, &cfg);
            UpdateWindow(hwnd);
            std::thread::sleep(Duration::from_millis(16));
        }
    }
}
