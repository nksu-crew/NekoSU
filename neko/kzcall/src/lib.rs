#![allow(dead_code)]

pub mod defs;
mod fd;
pub mod ioctl;
mod utils;
use anyhow::Result;
use proto::FeatureEntry;
use proto::ProfileEntry;
use uapi::*;
use utils::{cstr_lossy, get_u64, put_cstr, put_u32, put_u64};

pub fn set_manager_uid(uid: u32) -> Result<()> {
    let mut buf = uid.to_ne_bytes();
    ioctl::call(fmac_flag_IOC_SET_MANAGER_UID, &mut buf)?;
    Ok(())
}

pub fn set_sepolicy(payload: &[u8]) -> Result<i32> {
    if payload.is_empty() {
        return Ok(0);
    }
    ioctl::call_in(fmac_flag_IOC_SET_SEPOLICY, payload)
}

pub fn report_boot_complete() -> Result<()> {
    ioctl::call(fmac_flag_IOC_DISARM_SAFEMODE, &mut [])?;
    Ok(())
}

pub fn set_init_pgrp() -> Result<()> {
    let mut data = [];
    ioctl::call(fmac_flag_IOC_SET_INIT_PGRP, &mut data)?;
    Ok(())
}

pub fn check_kernel_safemode() -> Result<bool> {
    let mut data = [];
    Ok(ioctl::call(fmac_flag_IOC_GET_SAFEMODE, &mut data)? == 1)
}

pub fn set_profile(profile: &ProfileEntry) -> Result<()> {
    let mut req = nksu_profile {
        uid: profile.uid,
        caps: profile.caps,
        domain: [0; 64],
        ns: profile.ns as u32,
        root_uid: profile.root_uid,
    };

    let src = profile.domain.as_bytes();
    let n = core::cmp::min(src.len(), 63);
    for i in 0..n {
        req.domain[i] = src[i] as libc::c_char;
    }
    req.domain[n] = 0;

    ioctl::call_struct(fmac_flag_IOC_SET_PROFILE, &mut req)?;
    Ok(())
}

pub fn remove_profile(uid: u32) -> Result<()> {
    let mut data = uid.to_ne_bytes();
    ioctl::call(fmac_flag_IOC_REMOVE_PROFILE, &mut data)?;
    Ok(())
}

pub fn add_selinux_rule(
    src: &str,
    tgt: &str,
    cls: &str,
    perm: &str,
    effect: i32,
    invert: bool,
) -> Result<()> {
    let mut rule = nksu_selrule {
        src: [0; 64],
        tgt: [0; 64],
        cls: [0; 64],
        perm: [0; 64],
        effect,
        invert: i32::from(invert),
    };

    put_cstr(&mut rule.src, src);
    put_cstr(&mut rule.tgt, tgt);
    put_cstr(&mut rule.cls, cls);
    put_cstr(&mut rule.perm, perm);

    ioctl::call_struct(fmac_flag_IOC_SEL_ADD_RULE, &mut rule)?;
    Ok(())
}

pub fn list_profiles() -> Option<String> {
    let mut data = vec![0u8; NKSU_PROFILE_TEXT_MAX as usize];
    ioctl::call(fmac_flag_IOC_GET_PROFILES, &mut data).ok()?;
    Some(cstr_lossy(&data))
}

pub fn module_version() -> Option<String> {
    let mut data = [0u8; 64];
    ioctl::call(fmac_flag_IOC_GET_VERSION, &mut data).ok()?;
    Some(cstr_lossy(&data))
}

pub fn feature_list() -> Option<String> {
    let mut data = [0u8; NKSU_FEATURE_TEXT_MAX as usize];
    ioctl::call(fmac_flag_IOC_FEATURE_LIST, &mut data).ok()?;
    Some(cstr_lossy(&data))
}

pub fn feature_set(entry: &FeatureEntry) -> Result<()> {
    let mut data = [0u8; FMAC_DATA_FEATURE as usize];
    put_u32(&mut data, 0, entry.id as u32);
    put_u64(&mut data, FMAC_OFF_FEATURE_VALUE as usize, entry.value);
    ioctl::call(fmac_flag_IOC_FEATURE_SET, &mut data)?;
    Ok(())
}

pub fn feature_get(id: i32) -> Option<u64> {
    let mut data = [0u8; FMAC_DATA_FEATURE as usize];
    put_u32(&mut data, 0, id as u32);
    ioctl::call(fmac_flag_IOC_FEATURE_GET, &mut data).ok()?;
    Some(get_u64(&data, FMAC_OFF_FEATURE_VALUE as usize))
}
