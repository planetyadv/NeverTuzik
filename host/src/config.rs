use anyhow::Result;
use serde::Deserialize;

#[derive(Deserialize, Clone)]
pub struct Chain {
    pub rva: u64,
    #[serde(default)]
    pub offsets: Vec<u64>,
}

#[derive(Deserialize, Clone)]
pub struct LocalCfg {
    pub pos_off: u64,
    pub angles_off: u64,
    pub team_off: u64,
}

#[derive(Deserialize, Clone)]
pub struct EntityCfg {
    pub stride: u64,
    pub count_off: u64,
    pub list_off: u64,
    pub pos_off: u64,
    pub team_off: u64,
    pub health_off: u64,
}

#[derive(Deserialize, Clone)]
pub struct AimCfg {
    pub deg_per_count: f32,
    pub smooth: f32,
    pub fov_px: f32,
}

#[derive(Deserialize, Clone)]
pub struct Chains {
    pub local_player: Chain,
    pub entity_list: Chain,
}

#[derive(Deserialize, Clone)]
pub struct Config {
    pub module: String,
    pub guest_width: u32,
    pub guest_height: u32,
    pub fov_y_deg: f32,
    pub player_height: f32,
    pub chains: Chains,
    pub local: LocalCfg,
    pub entity: EntityCfg,
    pub aim: AimCfg,
}

impl Config {
    pub fn load(p: &str) -> Result<Self> {
        Ok(serde_json::from_str(&std::fs::read_to_string(p)?)?)
    }
}
