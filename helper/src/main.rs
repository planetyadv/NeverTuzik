use std::fs::{self, File};
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::os::unix::fs::FileExt;

fn find_pid(pkg: &str) -> Option<i32> {
    for e in fs::read_dir("/proc").ok()? {
        let e = e.ok()?;
        let name = e.file_name();
        let pid: i32 = name.to_string_lossy().parse().ok()?;
        if let Ok(cmd) = fs::read(format!("/proc/{}/cmdline", pid)) {
            if String::from_utf8_lossy(&cmd).contains(pkg) {
                return Some(pid);
            }
        }
    }
    None
}

fn read_maps(pid: i32) -> Vec<(u64, u64, String)> {
    let mut v = Vec::new();
    if let Ok(s) = fs::read_to_string(format!("/proc/{}/maps", pid)) {
        for line in s.lines() {
            let mut it = line.split_whitespace();
            let range = it.next().unwrap_or("");
            let _perms = it.next();
            let _off = it.next();
            let _dev = it.next();
            let _ino = it.next();
            let path = it.next().unwrap_or("").to_string();
            let mut r = range.split('-');
            let a = u64::from_str_radix(r.next().unwrap_or("0"), 16).unwrap_or(0);
            let b = u64::from_str_radix(r.next().unwrap_or("0"), 16).unwrap_or(0);
            v.push((a, b, path));
        }
    }
    v
}

fn handle(mut s: TcpStream, pid: i32, mem: &File) -> std::io::Result<()> {
    loop {
        let mut op = [0u8; 1];
        if s.read_exact(&mut op).is_err() {
            return Ok(());
        }
        match op[0] {
            0x01 => {
                let mut b = [0u8; 12];
                s.read_exact(&mut b)?;
                let addr = u64::from_le_bytes(b[0..8].try_into().unwrap());
                let len = u32::from_le_bytes(b[8..12].try_into().unwrap()) as usize;
                let mut buf = vec![0u8; len];
                let n = mem.read_at(&mut buf, addr).unwrap_or(0);
                s.write_all(&[0x81])?;
                s.write_all(&(n as u32).to_le_bytes())?;
                s.write_all(&buf[..n])?;
            }
            0x02 => {
                let mut b = [0u8; 12];
                s.read_exact(&mut b)?;
                let addr = u64::from_le_bytes(b[0..8].try_into().unwrap());
                let len = u32::from_le_bytes(b[8..12].try_into().unwrap()) as usize;
                let mut buf = vec![0u8; len];
                s.read_exact(&mut buf)?;
                let ok = mem.write_at(&buf, addr).is_ok();
                s.write_all(&[0x82, if ok { 1 } else { 0 }])?;
            }
            0x03 => {
                let maps = read_maps(pid);
                s.write_all(&[0x83])?;
                s.write_all(&(maps.len() as u32).to_le_bytes())?;
                for (a, b, path) in maps {
                    let name = path.as_bytes();
                    s.write_all(&a.to_le_bytes())?;
                    s.write_all(&(b - a).to_le_bytes())?;
                    s.write_all(&(name.len() as u16).to_le_bytes())?;
                    s.write_all(name)?;
                }
            }
            0x04 => {
                s.write_all(&[0x84])?;
                s.write_all(&pid.to_le_bytes())?;
            }
            0x05 => return Ok(()),
            _ => return Ok(()),
        }
    }
}

fn main() -> std::io::Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let port: u16 = args.get(1).and_then(|s| s.parse().ok()).unwrap_or(27099);
    let pkg = args
        .get(2)
        .map(|s| s.as_str())
        .unwrap_or("com.axlebolt.standoff2");

    let pid = loop {
        if let Some(p) = find_pid(pkg) {
            break p;
        }
        std::thread::sleep(std::time::Duration::from_millis(500));
    };

    let mem = fs::OpenOptions::new()
        .read(true)
        .write(true)
        .open(format!("/proc/{}/mem", pid))?;

    let listener = TcpListener::bind(("127.0.0.1", port))?;
    for stream in listener.incoming() {
        if let Ok(s) = stream {
            let _ = handle(s, pid, &mem);
        }
    }
    Ok(())
}
