# Reproducer: forked Groovy compiler daemon reuse leaks `jvmArgumentProviders` system properties between projects

Minimal, self-contained project demonstrating that a **reused forked Groovy compiler daemon**
retains JVM system properties contributed via `options.forkOptions.jvmArgumentProviders`, so one
project's system property is observed at compile time by a *different* project that reuses the
same daemon.

## Layout

- **`probe-transform`** — a global AST transformation (registered via `META-INF/services`) that,
  for every compiled source file, appends `pid`, the source file name, and the value of the
  `repro.marker` system property (as seen at compile time) to `build/probe.log`.
- **`producer`** — forks Groovy compilation and sets `-Drepro.marker=producer` **and**
  `-Dprobe.log=<root>/build/probe.log` via a `CommandLineArgumentProvider`.
- **`consumer`** — forks Groovy compilation and sets **only** `-Dprobe.log=<root>/build/probe.log`.
  It never sets `repro.marker`, so a correctly-isolated compile must observe `repro.marker=null`.
  It is ordered to run **after** `producer` (via `mustRunAfter`, an ordering rule only — not a
  dependency, so it does not change `consumer`'s compile classpath) so that `producer` is the one
  that starts the shared compiler daemon.
- **`verifyNoLeak`** (root task) — compiles both projects, prints `build/probe.log`, and fails if
  `consumer`'s compilation observed any `repro.marker` other than `null`.

`producer` and `consumer` have the **same** compile classpath (`groovy` + `probe-transform`), so
their forked compiler daemons are considered compatible and Gradle reuses one for the other.

## Run

Requires JDK 21. The Gradle wrapper pins **Gradle 9.6.0**.

```bash
./gradlew clean verifyNoLeak --max-workers=1 --no-build-cache
```

`--max-workers=1` makes the two compile tasks run sequentially so the daemon started for
`producer` is available to be reused by `consumer`.

## Expected result

`consumer` never sets `repro.marker`, so it should observe `repro.marker=null`, and
`verifyNoLeak` should pass:

```
pid=<X> compiling=Producer.groovy repro.marker=producer
pid=<Y> compiling=Consumer.groovy repro.marker=null
OK: each project observed its own repro.marker (no daemon leak).
```

## Actual result (the bug)

`producer` and `consumer` compile in the **same** daemon PID, and `consumer` observes
`producer`'s system property:

```
pid=74012 compiling=Producer.groovy repro.marker=producer
pid=74012 compiling=Consumer.groovy repro.marker=producer   <-- same PID; leaked value

> Task :verifyNoLeak FAILED
  LEAK: :consumer never set repro.marker yet its compilation observed -> ... repro.marker=producer
```

## Why

`forkOptions.jvmArgs` participate in the compiler-daemon reuse/compatibility decision, but
`forkOptions.jvmArgumentProviders` do not. The provider-contributed `-Drepro.marker=producer` is
applied to the daemon JVM at startup but is not part of the key Gradle uses to decide whether the
daemon can be reused for another task. `consumer` (which contributes no `repro.marker`) is treated
as compatible with `producer`'s daemon and reuses it, inheriting `producer`'s process-global
system property.

This makes `jvmArgumentProviders` unsafe for passing any per-task system property to a forked
compiler whenever compiler daemons are shared — a data-dependent correctness trap. We hit it in a
large multi-project build where a per-project `-Dbase.dir` (published via a
`CommandLineArgumentProvider`) leaked between modules and produced non-reproducible artifacts.
