// Executes scenarios against the vendored upstream alien-signals build and
// prints one trace per scenario. The Java side generates the scenarios and
// compares; this file only interprets, so the two sides share a description
// rather than a random-number generator.
//
//   node driver.mjs scenarios.json
//
import { readFileSync } from 'node:fs';
import { signal, computed, effect, startBatch, endBatch, setActiveSub } from './index.mjs';

const scenarios = JSON.parse(readFileSync(process.argv[2], 'utf8'));
const out = [];
const BUDGET = 2000;

class Budget extends Error {}

for (const sc of scenarios) {
  const log = [];
  let steps = 0;
  const note = (s) => {
    if (++steps > BUDGET) throw new Budget();
    log.push(s);
  };
  try {
    // A "wrapped" scenario holds each signal value in a fresh one-element
    // array, so every write is equal-but-not-identical. That is the axis the
    // int-valued scenarios structurally cannot reach: JS gates arrays by
    // identity, and the Java port is configured with Signals.UPSTREAM to do
    // the same, so the two must still agree step for step.
    const box   = sc.wrapped ? (n) => [n] : (n) => n;
    const unbox = sc.wrapped ? (v) => (v === undefined ? 0 : v[0])
                             : (v) => (v === undefined ? 0 : v);

    const sigs = sc.signals.map(v => signal(box(v)));
    const comps = [];
    // A computed that upstream never evaluated reads as undefined; the Java port
    // reads null for the same state. Both are "no value yet", and summing them
    // differs by language (NaN vs an unboxing NPE), not by implementation — so
    // the harness folds both to 0 and keeps the comparison about the library.
    const read = ([kind, i]) => {
      if (kind === 0) return unbox(sigs[i]());
      const v = comps[i]();
      return v === undefined ? 0 : v;
    };
    const val = (v) => (v === undefined ? 'null' : v);

    sc.computeds.forEach((spec, id) => {
      comps.push(computed(() => {
        let sum = 0;
        if (spec.mode === 0) {
          for (const d of spec.deps) sum += read(d);
        } else {
          const g = sigs[spec.gate]();
          const len = spec.deps.length;
          const take = ((g % len) + len) % len + 1;
          for (let k = 0; k < take && k < len; k++) sum += read(spec.deps[k]);
        }
        sum &= 0xffff;
        if (spec.write >= 0) sigs[spec.write](box((sum + 1) & 7));
        note('C' + id + '=' + sum);
        return sum;
      }));
    });

    const runCounts = sc.effects.map(() => 0);
    const disposers = [];
    const makeBody = (spec, id, tag) => () => {
      let sum = 0;
      for (const d of spec.deps) sum += read(d);
      sum &= 0xffff;
      note(tag + id + '=' + sum);
      const n = ++runCounts[id];
      if (spec.child) {
        effect(() => {
          let s2 = 0;
          for (const d of spec.child.deps) s2 += read(d);
          note('N' + id + '=' + (s2 & 0xffff));
        });
      }
      if (spec.write >= 0) sigs[spec.write](box((sum + n) & 7));
      if (spec.throwAt >= 0 && n === spec.throwAt) { note('T' + id); throw new Error('eff'); }
      if (spec.cleanup) return () => note('X' + id);
    };

    sc.effects.forEach((spec, id) => {
      try {
        disposers.push(effect(makeBody(spec, id, 'E')));
      } catch (e) {
        if (e instanceof Budget) throw e;
        note('!E' + id);
        disposers.push(() => {});
      }
    });

    for (const op of sc.ops) {
      note('|');
      try {
        switch (op.t) {
          case 'set':     note('s' + op.i + '=' + op.v); sigs[op.i](box(op.v)); break;
          case 'read':    note('r' + op.i + '=>' + val(comps[op.i]())); break;
          case 'batch':
            note('b');
            startBatch();
            try { for (const [i, v] of op.sets) sigs[i](box(v)); } finally { endBatch(); }
            break;
          case 'dispose': note('d' + op.i); disposers[op.i](); break;
          case 'untrack': {
            const prev = setActiveSub(undefined);
            try { note('u' + op.i + '=>' + val(comps[op.i]())); } finally { setActiveSub(prev); }
            break;
          }
        }
      } catch (e) {
        if (e instanceof Budget) throw e;
        note('!op');
      }
    }
    note('|final');
    for (let i = 0; i < comps.length; i++) {
      try { note('C' + i + ':' + val(comps[i]())); } catch (e) {
        if (e instanceof Budget) throw e;
        note('C' + i + ':!');
      }
    }
  } catch (e) {
    log.push(e instanceof Budget ? '!BUDGET' : '!THROW');
  }
  out.push(log.join(' '));
}

process.stdout.write(JSON.stringify(out));
