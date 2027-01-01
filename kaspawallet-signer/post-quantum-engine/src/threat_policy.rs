//! Authenticated Rust threat-feed policy.
//! Platform adapters must supply Android-Keystore-backed KeyProtector and an
//! app-private atomic store. Feed-supplied trust keys are never accepted.

use std::collections::BTreeMap;
use serde_json::Value;
use zeroize::Zeroizing;
use crate::{key_storage::{KeyProtector, ProtectorError}, slh_dsa::{VerifyingKey, PUBLIC_KEY_LEN}};

pub const MAX_FEED_BYTES: usize = 2 * 1024 * 1024;
pub const MAX_FEED_ENTRIES: usize = 100_000;
pub const MAX_FEED_AGE_SECS: u64 = 7 * 24 * 60 * 60;
pub const MAX_CLOCK_SKEW_SECS: u64 = 300;
const AAD: &[u8] = b"kaspa-wallet/threat-policy/v1";
const ROOT_CTX: &[u8] = b"kaspa-wallet/threat-root-enrollment/v1";
const ROTATE_CTX: &[u8] = b"kaspa-wallet/threat-key-rotation/v1";
const FEED_CTX: &[u8] = b"kaspa-wallet/threat-feed/v1";

pub trait ThreatStateStore {
    fn read_sealed(&self) -> Result<Option<Vec<u8>>, ThreatError>;
    fn write_sealed_atomic(&self, bytes: &[u8]) -> Result<(), ThreatError>;
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum ThreatCategory { Phishing, Scam, Sanctioned }
impl ThreatCategory {
    fn parse(s: &str) -> Result<Self, ThreatError> {
        match s { "phishing" => Ok(Self::Phishing), "scam" => Ok(Self::Scam), "sanctioned" => Ok(Self::Sanctioned), _ => Err(ThreatError::Malformed) }
    }
    fn text(&self) -> &'static str { match self { Self::Phishing => "phishing", Self::Scam => "scam", Self::Sanctioned => "sanctioned" } }
}
#[derive(Clone, Debug, Eq, PartialEq)]
pub enum Decision { Threat { category: ThreatCategory, source: String }, LocallyBlocked, UserReported, Unknown, FeedUnavailable }

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum ThreatError {
    Storage, Protector(ProtectorError), InvalidKey, NotEnrolled, KeyExpired,
    BadEnrollmentSignature, BadRotation, BadFeedSignature, Malformed, TooLarge,
    TooManyEntries, InvalidAddress, Expired, FutureTimestamp, SequenceRollback,
    Blocked(String), InvalidState,
}
impl core::fmt::Display for ThreatError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        write!(f, "{self:?}")
    }
}
impl std::error::Error for ThreatError {}
impl From<ProtectorError> for ThreatError { fn from(e: ProtectorError) -> Self { Self::Protector(e) } }

#[derive(Clone)]
struct TrustKey { bytes: [u8; PUBLIC_KEY_LEN], generation: u64, not_before: u64, expires_at: u64 }
#[derive(Clone)]
struct Entry { category: ThreatCategory, source: String, confidence: u8 }

#[derive(Clone, Default)]
pub struct ThreatPolicy {
    trust: Option<TrustKey>,
    sequence: u64,
    expires_at: u64,
    entries: BTreeMap<String, Entry>,
    blocks: BTreeMap<String, String>,
    reports: BTreeMap<String, String>,
}

fn statement(key: &[u8; PUBLIC_KEY_LEN], generation: u64, start: u64, end: u64) -> Vec<u8> {
    let mut out = b"KASPA-THREAT-TRUST-V1\0".to_vec();
    out.extend_from_slice(&generation.to_be_bytes());
    out.extend_from_slice(&start.to_be_bytes());
    out.extend_from_slice(&end.to_be_bytes());
    out.extend_from_slice(key);
    out
}
fn verify(key: &[u8; PUBLIC_KEY_LEN], msg: &[u8], sig: &[u8], ctx: &[u8]) -> Result<(), ThreatError> {
    VerifyingKey::from_bytes(*key).map_err(|_| ThreatError::InvalidKey)?
        .verify_with_context(msg, sig, ctx).map_err(|_| ThreatError::BadFeedSignature)
}
fn valid_address(a: &str) -> bool {
    kaspa_addresses::Address::try_from(a).is_ok()
}
fn bounded(s: &str, max: usize) -> Result<String, ThreatError> {
    let s = s.trim();
    if s.is_empty() || s.len() > max || s.chars().any(char::is_control) { return Err(ThreatError::Malformed); }
    Ok(s.to_owned())
}
fn key_hex(bytes: &[u8]) -> String {
    const H: &[u8] = b"0123456789abcdef";
    let mut s = String::with_capacity(bytes.len()*2);
    for b in bytes { s.push(H[(b >> 4) as usize] as char); s.push(H[(b & 15) as usize] as char); }
    s
}
fn from_hex<const N: usize>(s: &str) -> Result<[u8; N], ThreatError> {
    if s.len() != N*2 { return Err(ThreatError::InvalidState); }
    let mut out=[0u8;N];
    for (i,p) in s.as_bytes().chunks_exact(2).enumerate() {
        let n=|b:u8| match b { b'0'..=b'9'=>Some(b-b'0'),b'a'..=b'f'=>Some(b-b'a'+10),b'A'..=b'F'=>Some(b-b'A'+10),_=>None };
        out[i]=(n(p[0]).ok_or(ThreatError::InvalidState)?<<4)|n(p[1]).ok_or(ThreatError::InvalidState)?;
    }
    Ok(out)
}

impl ThreatPolicy {
    /// Decode the policy state after the Android adapter has authenticated it
    /// with Keystore AES-GCM. This method does not accept unauthenticated disk data.
    pub fn from_authenticated_state_json(input: &[u8]) -> Result<Self, ThreatError> {
        if input.len() > MAX_FEED_BYTES * 2 { return Err(ThreatError::TooLarge); }
        let value: Value = serde_json::from_slice(input).map_err(|_| ThreatError::InvalidState)?;
        Self::decode(&value)
    }

    /// Serialize state for the Android adapter to encrypt before persistence.
    pub fn to_state_json(&self) -> Result<Vec<u8>, ThreatError> {
        serde_json::to_vec(&self.encode()).map_err(|_| ThreatError::InvalidState)
    }

    pub fn load(store: &impl ThreatStateStore, protector: &impl KeyProtector) -> Result<Self, ThreatError> {
        let Some(sealed)=store.read_sealed()? else { return Ok(Self::default()) };
        let plain=Zeroizing::new(protector.open(AAD,&sealed)?);
        let v:Value=serde_json::from_slice(&plain).map_err(|_|ThreatError::InvalidState)?;
        Self::decode(&v)
    }
    pub fn persist(&self, store:&impl ThreatStateStore, protector:&impl KeyProtector)->Result<(),ThreatError>{
        let plain=Zeroizing::new(serde_json::to_vec(&self.encode()).map_err(|_|ThreatError::InvalidState)?);
        let sealed=protector.seal(AAD,&plain)?;
        store.write_sealed_atomic(&sealed)
    }

    /// First trust key is authorized by the release-provisioned root key only.
    pub fn enroll(&mut self, root:&[u8;PUBLIC_KEY_LEN], key:[u8;PUBLIC_KEY_LEN], generation:u64, start:u64, end:u64, signature:&[u8], now:u64)->Result<(),ThreatError>{
        if self.trust.is_some() || generation!=1 || start>now.saturating_add(MAX_CLOCK_SKEW_SECS) || end<=now || end<=start || end-start>365*24*3600 { return Err(ThreatError::InvalidKey); }
        VerifyingKey::from_bytes(key).map_err(|_|ThreatError::InvalidKey)?;
        let msg=statement(&key,generation,start,end);
        verify(root,&msg,signature,ROOT_CTX).map_err(|_|ThreatError::BadEnrollmentSignature)?;
        self.trust=Some(TrustKey{bytes:key,generation,not_before:start,expires_at:end});
        Ok(())
    }

    /// Rotation requires authorization from both the current feed key and root.
    pub fn rotate(&mut self, root:&[u8;PUBLIC_KEY_LEN], key:[u8;PUBLIC_KEY_LEN], generation:u64, start:u64, end:u64, old_sig:&[u8], root_sig:&[u8], now:u64)->Result<(),ThreatError>{
        let old=self.trust.as_ref().ok_or(ThreatError::NotEnrolled)?;
        if now<old.not_before || now>=old.expires_at { return Err(ThreatError::KeyExpired); }
        if generation!=old.generation+1 || start>now.saturating_add(MAX_CLOCK_SKEW_SECS) || end<=now || end<=start || end-start>365*24*3600 { return Err(ThreatError::BadRotation); }
        VerifyingKey::from_bytes(key).map_err(|_|ThreatError::InvalidKey)?;
        let msg=statement(&key,generation,start,end);
        verify(&old.bytes,&msg,old_sig,ROTATE_CTX).map_err(|_|ThreatError::BadRotation)?;
        verify(root,&msg,root_sig,ROOT_CTX).map_err(|_|ThreatError::BadRotation)?;
        self.trust=Some(TrustKey{bytes:key,generation,not_before:start,expires_at:end});
        Ok(())
    }

    /// Verify exact payload bytes before parsing. JSON schema v1: sequence,
    /// generated_at, expires_at, entries[{address,category,confidence,source}].
    pub fn install_feed(&mut self,payload:&[u8],signature:&[u8],now:u64)->Result<(),ThreatError>{
        if payload.is_empty() || payload.len()>MAX_FEED_BYTES { return Err(ThreatError::TooLarge); }
        let trust=self.trust.as_ref().ok_or(ThreatError::NotEnrolled)?;
        if now<trust.not_before || now>=trust.expires_at { return Err(ThreatError::KeyExpired); }
        verify(&trust.bytes,payload,signature,FEED_CTX).map_err(|_|ThreatError::BadFeedSignature)?;
        let v:Value=serde_json::from_slice(payload).map_err(|_|ThreatError::Malformed)?;
        if v.get("version").and_then(Value::as_u64)!=Some(1) { return Err(ThreatError::Malformed); }
        let seq=v.get("sequence").and_then(Value::as_u64).ok_or(ThreatError::Malformed)?;
        let generated=v.get("generated_at").and_then(Value::as_u64).ok_or(ThreatError::Malformed)?;
        let expires=v.get("expires_at").and_then(Value::as_u64).ok_or(ThreatError::Malformed)?;
        if seq<=self.sequence { return Err(ThreatError::SequenceRollback); }
        if generated>now.saturating_add(MAX_CLOCK_SKEW_SECS) { return Err(ThreatError::FutureTimestamp); }
        if expires<=now || expires<=generated || now.saturating_sub(generated)>MAX_FEED_AGE_SECS || expires-generated>MAX_FEED_AGE_SECS { return Err(ThreatError::Expired); }
        let rows=v.get("entries").and_then(Value::as_array).ok_or(ThreatError::Malformed)?;
        if rows.len()>MAX_FEED_ENTRIES { return Err(ThreatError::TooManyEntries); }
        let mut next=BTreeMap::new();
        for row in rows {
            let a=bounded(row.get("address").and_then(Value::as_str).ok_or(ThreatError::Malformed)?,128)?.to_ascii_lowercase();
            if !valid_address(&a) { return Err(ThreatError::InvalidAddress); }
            let category=ThreatCategory::parse(row.get("category").and_then(Value::as_str).ok_or(ThreatError::Malformed)?)?;
            let confidence=row.get("confidence").and_then(Value::as_u64).filter(|x|*x<=100).ok_or(ThreatError::Malformed)? as u8;
            let source=bounded(row.get("source").and_then(Value::as_str).ok_or(ThreatError::Malformed)?,128)?;
            if next.insert(a,Entry{category,source,confidence}).is_some() { return Err(ThreatError::Malformed); }
        }
        self.entries=next; self.sequence=seq; self.expires_at=expires;
        Ok(())
    }

    pub fn report(&mut self,address:&str,note:&str)->Result<(),ThreatError>{
        let a=address.trim().to_ascii_lowercase();
        if !valid_address(&a) { return Err(ThreatError::InvalidAddress); }
        if !self.reports.contains_key(&a) && self.reports.len()>=10_000 { return Err(ThreatError::Malformed); }
        self.reports.insert(a,bounded(note,512)?); Ok(())
    }
    pub fn block(&mut self,address:&str,reason:&str)->Result<(),ThreatError>{
        let a=address.trim().to_ascii_lowercase();
        if !valid_address(&a) { return Err(ThreatError::InvalidAddress); }
        self.blocks.insert(a,bounded(reason,256)?); Ok(())
    }
    pub fn unblock(&mut self,address:&str){self.blocks.remove(&address.trim().to_ascii_lowercase());}

    pub fn decision(&self,address:&str,now:u64)->Decision{
        let a=address.trim().to_ascii_lowercase();
        if self.blocks.contains_key(&a){return Decision::LocallyBlocked;}
        if now<self.expires_at {
            if let Some(e)=self.entries.get(&a){let _confidence=e.confidence;return Decision::Threat{category:e.category.clone(),source:e.source.clone()};}
        }
        if self.reports.contains_key(&a){return Decision::UserReported;}
        if self.expires_at==0 || now>=self.expires_at {Decision::FeedUnavailable}else{Decision::Unknown}
    }
    /// Invoke inside Rust immediately before transaction generation/signing.
    /// User reports and unknown addresses warn but do not block by themselves.
    pub fn enforce_before_signing(&self,address:&str,now:u64)->Result<(),ThreatError>{
        match self.decision(address,now){
            Decision::Threat{category,source}=>Err(ThreatError::Blocked(format!("{} ({source})",category.text()))),
            Decision::LocallyBlocked=>Err(ThreatError::Blocked("explicit local block".into())),
            _=>Ok(())
        }
    }

    fn encode(&self)->Value{
        let trust=self.trust.as_ref().map(|t|serde_json::json!({"key":key_hex(&t.bytes),"generation":t.generation,"not_before":t.not_before,"expires_at":t.expires_at}));
        let entries:Vec<Value>=self.entries.iter().map(|(a,e)|serde_json::json!({"address":a,"category":e.category.text(),"source":e.source,"confidence":e.confidence})).collect();
        serde_json::json!({"version":1,"trust":trust,"sequence":self.sequence,"expires_at":self.expires_at,"entries":entries,"blocks":self.blocks,"reports":self.reports})
    }
    fn decode(v:&Value)->Result<Self,ThreatError>{
        if v.get("version").and_then(Value::as_u64)!=Some(1){return Err(ThreatError::InvalidState);}
        let trust=match v.get("trust"){None|Some(Value::Null)=>None,Some(t)=>{
            let key=from_hex::<PUBLIC_KEY_LEN>(t.get("key").and_then(Value::as_str).ok_or(ThreatError::InvalidState)?)?;
            VerifyingKey::from_bytes(key).map_err(|_|ThreatError::InvalidState)?;
            Some(TrustKey{bytes:key,generation:t["generation"].as_u64().ok_or(ThreatError::InvalidState)?,not_before:t["not_before"].as_u64().ok_or(ThreatError::InvalidState)?,expires_at:t["expires_at"].as_u64().ok_or(ThreatError::InvalidState)?})
        }};
        let mut entries=BTreeMap::new();
        for row in v["entries"].as_array().ok_or(ThreatError::InvalidState)?{
            let a=row["address"].as_str().ok_or(ThreatError::InvalidState)?.to_owned();
            if !valid_address(&a){return Err(ThreatError::InvalidState);}
            let e=Entry{category:ThreatCategory::parse(row["category"].as_str().ok_or(ThreatError::InvalidState)?)?,source:bounded(row["source"].as_str().ok_or(ThreatError::InvalidState)?,128)?,confidence:row["confidence"].as_u64().filter(|x|*x<=100).ok_or(ThreatError::InvalidState)? as u8};
            if entries.insert(a,e).is_some(){return Err(ThreatError::InvalidState);}
        }
        let parse_map=|v:&Value|->Result<BTreeMap<String,String>,ThreatError>{
            let mut out=BTreeMap::new(); for (a,n) in v.as_object().ok_or(ThreatError::InvalidState)?{
                if !valid_address(a){return Err(ThreatError::InvalidState);}
                out.insert(a.clone(),bounded(n.as_str().ok_or(ThreatError::InvalidState)?,512)?);
            } Ok(out)
        };
        let blocks=parse_map(&v["blocks"])?; let reports=parse_map(&v["reports"])?;
        if entries.len()>MAX_FEED_ENTRIES || reports.len()>10_000{return Err(ThreatError::InvalidState);}
        Ok(Self{trust,sequence:v["sequence"].as_u64().ok_or(ThreatError::InvalidState)?,expires_at:v["expires_at"].as_u64().ok_or(ThreatError::InvalidState)?,entries,blocks,reports})
    }
}

#[cfg(test)]
mod tests{
    use super::*;
    use crate::slh_dsa::SigningKey;
    const NOW:u64=1_800_000_000;
    const ADDRESS:&str="kaspa:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svf4dr4c8a";
    fn setup()->(ThreatPolicy,SigningKey,SigningKey){
        let mut p=ThreatPolicy::default(); let(root,rpub)=SigningKey::generate().unwrap(); let(feed,fpub)=SigningKey::generate().unwrap();
        let m=statement(&fpub.to_bytes(),1,NOW-1,NOW+3600); let s=root.sign_with_context(&m,ROOT_CTX).unwrap();
        p.enroll(&rpub.to_bytes(),fpub.to_bytes(),1,NOW-1,NOW+3600,&s,NOW).unwrap(); (p,root,feed)
    }
    #[test] fn signed_feed_blocks_before_signing_and_rejects_rollback(){
        let(mut p,_,feed)=setup(); let payload=serde_json::json!({"version":1,"sequence":1,"generated_at":NOW-1,"expires_at":NOW+600,"entries":[{"address":ADDRESS,"category":"phishing","confidence":99,"source":"trusted-feed"}]}).to_string();
        let sig=feed.sign_with_context(payload.as_bytes(),FEED_CTX).unwrap(); p.install_feed(payload.as_bytes(),&sig,NOW).unwrap();
        assert!(matches!(p.decision(ADDRESS,NOW),Decision::Threat{..})); assert!(matches!(p.enforce_before_signing(ADDRESS,NOW),Err(ThreatError::Blocked(_))));
        assert_eq!(p.install_feed(payload.as_bytes(),&sig,NOW),Err(ThreatError::SequenceRollback));
    }
    #[test] fn unsigned_tampered_and_expired_feed_rejected(){
        let(mut p,_,feed)=setup(); let payload=br#"{"version":1,"sequence":1,"generated_at":1799999999,"expires_at":1800000600,"entries":[]}"#;
        assert_eq!(p.install_feed(payload,b"bad",NOW),Err(ThreatError::BadFeedSignature));
        let sig=feed.sign_with_context(payload,FEED_CTX).unwrap(); p.install_feed(payload,&sig,NOW).unwrap();
        assert_eq!(p.decision(ADDRESS,NOW+601),Decision::FeedUnavailable);
    }
    #[test] fn rotation_requires_old_and_root_signatures(){
        let(mut p,root,old)=setup(); let(_,new)=SigningKey::generate().unwrap();
        let m=statement(&new.verifying_key().to_bytes(),2,NOW,NOW+3600);
        let oldsig=old.sign_with_context(&m,ROTATE_CTX).unwrap(); let rootsig=root.sign_with_context(&m,ROOT_CTX).unwrap();
        p.rotate(&root.verifying_key().to_bytes(),new.verifying_key().to_bytes(),2,NOW,NOW+3600,&oldsig,&rootsig,NOW).unwrap();
    }
    #[test] fn report_is_not_block_but_explicit_local_block_is(){
        let mut p=ThreatPolicy::default(); p.report(ADDRESS,"reported by user").unwrap();
        assert_eq!(p.decision(ADDRESS,NOW),Decision::UserReported); assert!(p.enforce_before_signing(ADDRESS,NOW).is_ok());
        p.block(ADDRESS,"user block").unwrap(); assert!(matches!(p.enforce_before_signing(ADDRESS,NOW),Err(ThreatError::Blocked(_))));
    }
    #[test] fn unknown_address_is_not_malicious(){
        let p=ThreatPolicy::default(); assert_eq!(p.decision(ADDRESS,NOW),Decision::FeedUnavailable); assert!(p.enforce_before_signing(ADDRESS,NOW).is_ok());
    }
}
