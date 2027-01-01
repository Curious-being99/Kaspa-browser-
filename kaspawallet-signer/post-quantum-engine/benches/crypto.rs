use criterion::{black_box, criterion_group, criterion_main, Criterion};
use kaspa_post_quantum_engine::slh_dsa::SigningKey;

fn benchmarks(c: &mut Criterion) {
    c.bench_function("slh_dsa_shake_256f/keygen", |b| b.iter(|| black_box(SigningKey::generate().expect("OS CSPRNG"))));
    let (key, public) = SigningKey::generate().expect("OS CSPRNG");
    let message = b"Kaspa post-quantum benchmark payload";
    let signature = key.sign(message).expect("signature");
    c.bench_function("slh_dsa_shake_256f/sign", |b| b.iter(|| black_box(key.sign(black_box(message)).expect("signature"))));
    c.bench_function("slh_dsa_shake_256f/verify", |b| b.iter(|| black_box(public.verify(black_box(message), black_box(&signature)).expect("verification"))));
}
criterion_group!(benches, benchmarks);
criterion_main!(benches);
