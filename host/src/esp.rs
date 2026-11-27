use crate::config::{Chain, Config};
use crate::mem::Mem;
use anyhow::Result;

#[derive(Clone, Copy, Default)]
pub struct Vec3 {
    pub x: f32,
    pub y: f32,
    pub z: f32,
}

#[derive(Clone, Copy)]
pub struct Local {
    pub pos: Vec3,
    pub yaw: f32,
    pub pitch: f32,
    pub team: i32,
}

#[derive(Clone, Copy)]
pub struct Ent {
    pub pos: Vec3,
    pub team: i32,
    pub health: f32,
}

#[derive(Clone, Copy)]
pub struct Box {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
}

pub fn resolve(m: &mut Mem, base: u64, c: &Chain) -> Result<u64> {
    let mut p = base.wrapping_add(c.rva);
    for off in &c.offsets {
        p = m.read_u64(p.wrapping_add(*off))?;
    }
    Ok(p)
}

pub fn local(m: &mut Mem, base: u64, cfg: &Config) -> Result<Local> {
    let p = resolve(m, base, &cfg.chains.local_player)?;
    if p == 0 {
        anyhow::bail!("null local player");
    }
    let pos = m.read_vec3(p.wrapping_add(cfg.local.pos_off))?;
    let (yaw, pitch) = m.read_angles(p.wrapping_add(cfg.local.angles_off))?;
    let team = m.read_i32(p.wrapping_add(cfg.local.team_off))?;
    Ok(Local {
        pos,
        yaw,
        pitch,
        team,
    })
}

pub fn entities(m: &mut Mem, base: u64, cfg: &Config) -> Result<Vec<Ent>> {
    let lp = resolve(m, base, &cfg.chains.entity_list)?;
    if lp == 0 {
        return Ok(vec![]);
    }
    let count = m.read_i32(lp.wrapping_add(cfg.entity.count_off))?;
    let arr = m.read_u64(lp.wrapping_add(cfg.entity.list_off))?;
    if arr == 0 || count <= 0 || count > 64 {
        return Ok(vec![]);
    }
    let mut out = Vec::with_capacity(count as usize);
    for i in 0..count as u64 {
        let e = m.read_u64(arr.wrapping_add(i * cfg.entity.stride))?;
        if e == 0 {
            continue;
        }
        out.push(Ent {
            pos: m.read_vec3(e.wrapping_add(cfg.entity.pos_off))?,
            team: m.read_i32(e.wrapping_add(cfg.entity.team_off))?,
            health: m.read_f32(e.wrapping_add(cfg.entity.health_off))?,
        });
    }
    Ok(out)
}

pub fn project(l: &Local, e: &Ent, cfg: &Config) -> Option<Box> {
    let rx = e.pos.x - l.pos.x;
    let ry = e.pos.y - l.pos.y;
    let rz = e.pos.z - l.pos.z;

    let (sy, cy) = l.yaw.to_radians().sin_cos();
    let (sp, cp) = l.pitch.to_radians().sin_cos();

    let fwd = [sy * cp, sp, cy * cp];
    let right = [cy, 0.0, -sy];
    let up = [-sy * sp, cp, -cy * sp];

    let z = rx * fwd[0] + ry * fwd[1] + rz * fwd[2];
    if z <= 0.1 {
        return None;
    }
    let x = rx * right[0] + ry * right[1] + rz * right[2];
    let y = rx * up[0] + ry * up[1] + rz * up[2];

    let w = cfg.guest_width as f32;
    let h = cfg.guest_height as f32;
    let aspect = w / h;
    let tan_half = (cfg.fov_y_deg.to_radians() * 0.5).tan();

    let ndc_x = x / (z * tan_half * aspect);
    let ndc_y = y / (z * tan_half);

    let sx = (ndc_x * 0.5 + 0.5) * w;
    let sy2 = (1.0 - (ndc_y * 0.5 + 0.5)) * h;

    if sx < -200.0 || sx > w + 200.0 || sy2 < -200.0 || sy2 > h + 200.0 {
        return None;
    }

    let px_h = (cfg.player_height / z) * (h / (2.0 * tan_half));
    let px_w = px_h * 0.45;
    Some(Box {
        x: sx - px_w * 0.5,
        y: sy2 - px_h * 0.5,
        w: px_w,
        h: px_h,
    })
}

pub fn best_target(l: &Local, ents: &[Ent], cfg: &Config) -> Option<Ent> {
    let cx = cfg.guest_width as f32 * 0.5;
    let cy = cfg.guest_height as f32 * 0.5;
    let mut best: Option<(f32, Ent)> = None;
    for e in ents {
        if e.team == l.team || e.health <= 0.0 {
            continue;
        }
        if let Some(b) = project(l, e, cfg) {
            let bx = b.x + b.w * 0.5;
            let by = b.y + b.h * 0.15;
            let d = ((bx - cx).powi(2) + (by - cy).powi(2)).sqrt();
            if d <= cfg.aim.fov_px && best.map_or(true, |(bd, _)| d < bd) {
                best = Some((d, *e));
            }
        }
    }
    best.map(|(_, e)| e)
}

pub fn aim_delta(l: &Local, e: &Ent, cfg: &Config) -> (i32, i32) {
    let rx = e.pos.x - l.pos.x;
    let ry = (e.pos.y + 1.2) - l.pos.y;
    let rz = e.pos.z - l.pos.z;

    let desired_yaw = rx.atan2(rz).to_degrees();
    let horiz = (rx * rx + rz * rz).sqrt();
    let desired_pitch = ry.atan2(horiz).to_degrees();

    let mut dyaw = desired_yaw - l.yaw;
    while dyaw > 180.0 {
        dyaw -= 360.0;
    }
    while dyaw < -180.0 {
        dyaw += 360.0;
    }
    let dpitch = desired_pitch - l.pitch;

    let k = cfg.aim.deg_per_count;
    let dx = (dyaw / k * cfg.aim.smooth) as i32;
    let dy = (-dpitch / k * cfg.aim.smooth) as i32;
    (dx, dy)
}
