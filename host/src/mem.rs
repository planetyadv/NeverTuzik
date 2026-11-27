use anyhow::{bail, Result};
use std::io::{Read, Write};
use std::net::TcpStream;

pub struct Mem {
    s: TcpStream,
}

impl Mem {
    pub fn connect(addr: &str) -> Result<Self> {
        let s = TcpStream::connect(addr)?;
        s.set_nodelay(true)?;
        Ok(Self { s })
    }

    pub fn read(&mut self, addr: u64, len: usize) -> Result<Vec<u8>> {
        self.s.write_all(&[0x01])?;
        self.s.write_all(&addr.to_le_bytes())?;
        self.s.write_all(&(len as u32).to_le_bytes())?;
        let mut hdr = [0u8; 5];
        self.s.read_exact(&mut hdr)?;
        if hdr[0] != 0x81 {
            bail!("bad read opcode");
        }
        let n = u32::from_le_bytes(hdr[1..5].try_into().unwrap()) as usize;
        let mut buf = vec![0u8; n];
        self.s.read_exact(&mut buf)?;
        Ok(buf)
    }

    #[allow(dead_code)]
    pub fn write(&mut self, addr: u64, data: &[u8]) -> Result<()> {
        self.s.write_all(&[0x02])?;
        self.s.write_all(&addr.to_le_bytes())?;
        self.s.write_all(&(data.len() as u32).to_le_bytes())?;
        self.s.write_all(data)?;
        let mut hdr = [0u8; 2];
        self.s.read_exact(&mut hdr)?;
        if hdr[0] != 0x82 || hdr[1] != 1 {
            bail!("write failed");
        }
        Ok(())
    }

    pub fn read_u64(&mut self, addr: u64) -> Result<u64> {
        let b = self.read(addr, 8)?;
        if b.len() < 8 {
            bail!("short read");
        }
        Ok(u64::from_le_bytes(b[..8].try_into().unwrap()))
    }

    pub fn read_i32(&mut self, addr: u64) -> Result<i32> {
        let b = self.read(addr, 4)?;
        if b.len() < 4 {
            bail!("short read");
        }
        Ok(i32::from_le_bytes(b[..4].try_into().unwrap()))
    }

    pub fn read_f32(&mut self, addr: u64) -> Result<f32> {
        let b = self.read(addr, 4)?;
        if b.len() < 4 {
            bail!("short read");
        }
        Ok(f32::from_le_bytes(b[..4].try_into().unwrap()))
    }

    pub fn read_vec3(&mut self, addr: u64) -> Result<crate::esp::Vec3> {
        let b = self.read(addr, 12)?;
        if b.len() < 12 {
            bail!("short read");
        }
        Ok(crate::esp::Vec3 {
            x: f32::from_le_bytes(b[0..4].try_into().unwrap()),
            y: f32::from_le_bytes(b[4..8].try_into().unwrap()),
            z: f32::from_le_bytes(b[8..12].try_into().unwrap()),
        })
    }

    pub fn read_angles(&mut self, addr: u64) -> Result<(f32, f32)> {
        let b = self.read(addr, 8)?;
        if b.len() < 8 {
            bail!("short read");
        }
        Ok((
            f32::from_le_bytes(b[0..4].try_into().unwrap()),
            f32::from_le_bytes(b[4..8].try_into().unwrap()),
        ))
    }

    pub fn modules(&mut self) -> Result<Vec<(String, u64, u64)>> {
        self.s.write_all(&[0x03])?;
        let mut hdr = [0u8; 5];
        self.s.read_exact(&mut hdr)?;
        if hdr[0] != 0x83 {
            bail!("bad modules opcode");
        }
        let count = u32::from_le_bytes(hdr[1..5].try_into().unwrap());
        let mut out = Vec::with_capacity(count as usize);
        for _ in 0..count {
            let mut b = [0u8; 18];
            self.s.read_exact(&mut b)?;
            let base = u64::from_le_bytes(b[0..8].try_into().unwrap());
            let size = u64::from_le_bytes(b[8..16].try_into().unwrap());
            let nl = u16::from_le_bytes(b[16..18].try_into().unwrap()) as usize;
            let mut name = vec![0u8; nl];
            self.s.read_exact(&mut name)?;
            out.push((String::from_utf8_lossy(&name).into_owned(), base, size));
        }
        Ok(out)
    }

    pub fn module_base(&mut self, name: &str) -> Result<u64> {
        for (path, base, _size) in self.modules()? {
            if path.ends_with(name) {
                return Ok(base);
            }
        }
        bail!("module {} not found", name)
    }
}
