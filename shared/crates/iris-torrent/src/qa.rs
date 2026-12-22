//! Bounded per-core QA memory. Producers retain weak handles to one specific record.
use parking_lot::Mutex;
use std::{collections::VecDeque, sync::{Arc,Weak}, time::{Duration,Instant}};
use iris_model::ErrorCode;

const RECORDS: usize = 32;
const EVENTS: usize = 128;
const RETAIN: Duration = Duration::from_secs(30);

#[derive(Clone, Copy, PartialEq, Eq)]
pub struct Key(pub [u8; 17], pub u64);

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Stage { Ffi, Resolve, Magnet, Release, Terminal }
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Outcome { Start, Ok, Error, Cancelled, Timeout, Unknown }

impl Outcome {
    pub fn from_code(code: ErrorCode) -> Self {
        match code {
            ErrorCode::Cancelled => Self::Cancelled,
            ErrorCode::Timeout => Self::Timeout,
            _ => Self::Error,
        }
    }
}

#[derive(Clone)]
pub struct Event {
    pub seq: u64,
    pub elapsed_ms: u64,
    pub stage: Stage,
    pub attempt: u64,
    pub outcome: Outcome,
    pub counts: Vec<(&'static str, u64)>,
}

pub struct Snapshot {
    pub ended: bool,
    pub dropped: u64,
    pub events: Vec<Event>,
}

struct Record {
    start: Instant,
    ended: Option<Instant>,
    seq: u64,
    dropped: u64,
    events: VecDeque<Event>,
}

impl Record {
    fn expired(&self) -> bool {
        self.ended.is_some_and(|t| t.elapsed() >= RETAIN)
    }
}

#[derive(Default)]
pub struct Store(Mutex<VecDeque<(Key, Arc<Mutex<Record>>)>>);

impl Store {
    pub fn begin(&self, key: Key, attempt: u64) -> Trace {
        let mut records = self.0.lock();
        records.retain(|(_,r)| !r.lock().expired());
        if let Some((_,r))=records.iter().find(|(k,_)| *k==key) {
            return Trace(Arc::downgrade(r),attempt);
        }
        if records.len() == RECORDS { records.pop_front(); }
        let record = Arc::new(Mutex::new(Record {
            start: Instant::now(),ended:None,seq:0,dropped:0,events:Default::default(),
        }));
        let trace = Trace(Arc::downgrade(&record),attempt);
        records.push_back((key,record));
        trace
    }

    pub fn snapshot(&self,key: Key) -> Option<Snapshot> {
        let records = self.0.lock();
        let record=records.iter().find(|(k,_)| *k==key)?.1.lock();
        if record.expired() {return None;}
        Some(Snapshot {
            ended:record.ended.is_some(),
            dropped:record.dropped,
            events:record.events.iter().cloned().collect(),
        })
    }
}

#[derive(Clone, Default)]
pub struct Trace(Weak<Mutex<Record>>,u64);
tokio::task_local! {static CALL: Trace;}

impl Trace {
    pub fn current() -> Self { CALL.try_with(Clone::clone).unwrap_or_default() }

    pub fn same_record(&self, other:&Self)->bool {self.0.ptr_eq(&other.0)}

    pub async fn scope<F: Future>(&self, f:F)->F::Output {
        CALL.scope(self.clone(),f).await
    }

    pub fn mark(&self, stage: Stage, result: Outcome) {
        self.push(stage,result,Vec::new());
    }

    fn push(&self,stage:Stage,outcome:Outcome,counts:Vec<(&'static str,u64)>) {
        let Some(record)=self.0.upgrade() else {return};
        let mut r=record.lock();
        if r.expired() {return;}
        if stage==Stage::Terminal {
            if r.ended.is_some(){return;}
            r.ended=Some(Instant::now());
        }
        if r.events.len()==EVENTS {
            r.events.pop_front();
            r.dropped=r.dropped.saturating_add(1);
        }
        r.seq+=1;
        let event=Event{seq:r.seq,elapsed_ms:r.start.elapsed().as_millis() as u64,stage,attempt:self.1,outcome,counts};
        r.events.push_back(event);
    }

    pub(crate) fn files(&self,n:usize){
        self.push(Stage::Magnet,Outcome::Ok,vec![("videoFiles",n as u64)]);
    }

    pub(crate) fn first_read(&self,result:Outcome,bytes:usize){
        self.push(Stage::Magnet,result,vec![("firstRead",1),("bytes",bytes as u64)]);
    }

    pub(crate) fn enabled(&self)->bool { self.0.strong_count()>0 }
}

const KEYS:&[&str]=include!(concat!(env!("OUT_DIR"),"/qa_keys.rs"));

// SAFETY: the opaque pointer borrows the session owner's boxed Trace. Only the
// joined worker calls back. Values are borrowed for this call and never retained.
pub(super) unsafe extern "C" fn observe(ctx:*const std::ffi::c_void,values:*const u32,len:u32){
    if ctx.is_null() || values.is_null() || len as usize != KEYS.len(){return;}
    let _=std::panic::catch_unwind(|| {
        let trace=unsafe {&*ctx.cast::<Trace>()};
        let values=unsafe {std::slice::from_raw_parts(values,KEYS.len())};
        let counts=KEYS.iter().zip(values).filter_map(|(&k,&v)| (v!=u32::MAX).then_some((k,v as u64))).collect();
        trace.push(Stage::Magnet,Outcome::Unknown,counts);
    });
}

#[cfg(test)]
mod tests;
