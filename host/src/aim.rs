use winapi::um::winuser::{
    GetAsyncKeyState, SendInput, INPUT, INPUT_MOUSE, MOUSEEVENTF_MOVE, MOUSEINPUT, VK_RBUTTON,
};

pub fn held() -> bool {
    unsafe { (GetAsyncKeyState(VK_RBUTTON) as u16 & 0x8000) != 0 }
}

pub fn move_mouse(dx: i32, dy: i32) {
    if dx == 0 && dy == 0 {
        return;
    }
    unsafe {
        let mut inp: INPUT = std::mem::zeroed();
        inp.type_ = INPUT_MOUSE;
        *inp.u.mi_mut() = MOUSEINPUT {
            dx,
            dy,
            mouseData: 0,
            dwFlags: MOUSEEVENTF_MOVE,
            time: 0,
            dwExtraInfo: 0,
        };
        SendInput(1, &mut inp, std::mem::size_of::<INPUT>() as i32);
    }
}
