mod aim;
mod config;
mod esp;
mod mem;
mod overlay;

use anyhow::Result;
use clap::Parser;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

#[derive(Parser)]
struct Args {
    #[arg(long, default_value = "127.0.0.1:27099")]
    helper: String,
    #[arg(long, default_value = "offsets.json")]
    offsets: String,
    #[arg(long, default_value_t = true)]
    esp: bool,
    #[arg(long, default_value_t = false)]
    aim: bool,
}

fn main() -> Result<()> {
    let args = Args::parse();
    let cfg = config::Config::load(&args.offsets)?;
    let mut m = mem::Mem::connect(&args.helper)?;
    let base = m.module_base(&cfg.module)?;
    println!("{} @ {:#x}", cfg.module, base);

    let boxes: Arc<Mutex<Vec<esp::Box>>> = Arc::new(Mutex::new(Vec::new()));

    if args.esp {
        let b = boxes.clone();
        let c = cfg.clone();
        std::thread::spawn(move || overlay::run(b, c));
    }

    loop {
        let frame = Instant::now();

        if let Ok(local) = esp::local(&mut m, base, &cfg) {
            let mut out = Vec::new();
            if let Ok(ents) = esp::entities(&mut m, base, &cfg) {
                for e in &ents {
                    if e.team == local.team || e.health <= 0.0 {
                        continue;
                    }
                    if let Some(b) = esp::project(&local, e, &cfg) {
                        out.push(b);
                    }
                }
                if args.aim && aim::held() {
                    if let Some(t) = esp::best_target(&local, &ents, &cfg) {
                        let (dx, dy) = esp::aim_delta(&local, &t, &cfg);
                        aim::move_mouse(dx, dy);
                    }
                }
            }
            *boxes.lock().unwrap() = out;
        }

        let dt = frame.elapsed();
        if dt < Duration::from_millis(16) {
            std::thread::sleep(Duration::from_millis(16) - dt);
        }
    }
}
