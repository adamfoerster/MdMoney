# MdMoney

A personal-finance app whose **database is plain Markdown** inside an Obsidian vault. Built with
**Kotlin Multiplatform + Compose Multiplatform** for **Android, iOS, and desktop (JVM)**, structured
to add a **wasmJs** web target later. Dependencies are kept to a minimum (no DI framework, no
database, no networking, no serialization library).

## Concept

An **account** is a subfolder of your vault. Each expense line item is one Markdown note whose YAML
frontmatter holds twelve monthly amounts plus a paid flag, matching the format already used in the
`nubank/` sample folder:

```yaml
---
title: Educbank - Escola Helen
category: "[[educação|Educação]]"
account: "[[Nubank|Nubank]]"
year: 2026
type: recurring-variable      # eventual | recurring-fixed | recurring-variable
period: Mensal
subStatus: Active
jan: 1232.5
jan-paid: true
feb: 1232.5
feb-paid: true
# … mar … dec, each with a *-paid flag
---
```

`category:` and `account:` are **wikilinks** into the notes that describe them (see below), quoted
because Obsidian reads a bare `[[x]]` in a property as a list rather than a link. In both, the link's
**target is the identity** and the display half is only presentation — read from the target's own
note, never from the link text, so renaming a category in Obsidian renames it everywhere without
touching a single expense. A plain `category: educação` from before links existed is read as exactly
the same category, so an un-migrated vault keeps working; `./gradlew :composeApp:migrateVault` (below)
brings one forward.

Four kinds of line item, all expressed over the same twelve monthly slots:

- **eventual** — a one-off amount in a single month (a legacy shape; new one-offs go to a ledger, see
  below).
- **recurring-fixed** — the same amount every month (auto-filled).
- **recurring-variable** — recurs, but you enter each month's amount as the bill arrives.
- **income** — money coming *in* (salary, bonus) rather than out. Amounts are entered per month like
  a variable bill, and a month's `*-paid` flag reads as **received**. Income carries no recurrence of
  its own, and a note without a `type:` is always read as an expense — so existing vaults are
  unaffected.

Reading is tolerant of the legacy Portuguese `fev` key; writing standardizes to `feb`. Unknown
frontmatter keys (e.g. `renewal_date`) and the note body are preserved on save. The older `conta:`
key is the plain-text ancestor of `account:`: nothing reads it any more, and it is never added to a
new note, but where it exists it is left exactly as written.

### Categories

A category is a note in the vault's **`categories/` folder**, and its file name is its identity:

```yaml
---
type: category
title: Casa
description: Tudo o que a casa consome — água, luz, seguro, manutenção.
---
```

`categories/` sits beside the account folders but is **not an account**, and the app never lists it as
one. Because every expense links to it, a category collects the backlinks of everything filed under it
and can be described in prose like any other note. The app creates a note for any category it sees
without one — so no link it writes ever dangles — but never edits one that exists: the title and
description are yours.

### One-off spending: ledger notes

A coffee and a parking ticket shouldn't each become a file. One-offs are grouped into **one note per
account / month / group**, named `<year> <Mon> - <group>.md`, holding a table of purchases whose
`total` is their sum:

```yaml
---
title: Alimentação
category: "[[food|Alimentação]]"
account: "[[nubank|Nubank]]"
year: 2026
month: July
total: 26.78
---

| Date     | Note         | Amount |
| -------- | ------------ | ------ |
| 20260715 | Starbucks    | 10.23  |
| 20260715 | Seven Eleven | 5.32   |
| 20260714 | Starbucks    | 11.23  |
```

A note is read as a ledger when it has a `month:` key **and none of the twelve monthly amounts**
(`jan:` … `dec:`, or their `*-paid` flags), so existing vaults keep working. Both halves matter: an
Obsidian template applied over a folder can stamp `month:` onto notes that are plainly yearly bills,
and reading one as a ledger would throw away its whole year. A ledger keeps its money in the table,
never in month keys. Its `total` is always recomputed from the rows, and it shows up like any other
line item — a row carrying that total in its month, **already paid**, since you record a purchase
after making it. Prose and unknown keys around the table are preserved. The Annual grid and Home open
the ledger rather than a value editor, because the amount is derived from the table.

Each account also has an optional **metadata note at the vault root** (`<vault>/<Account>.md`) whose
frontmatter records the opening balance per year:

```yaml
type: account
account: nubank
title: Nubank
initial-2026: 1200
```

`title:` is what the `account:` links display; the folder name remains the account's identity, which
is why the two are free to differ in casing.

Statement import also remembers what it brought in, as an `imports:` list in the same note, newest
first and capped at 20 — one quoted item per file, `file | period start | period end | imported on |
lines added` (a period the statement did not print is `-`):

```yaml
imports:
  - "Fatura_08.pdf | 2026-07-24 | 2026-08-21 | 2026-11-05 | 24"
```

Importing a file of the same name again replaces its item. It is a reminder for you, not a lock: the
duplicate check still goes by the lines themselves.

Statement import can also file a line under an existing **plain** note (a recurring bill or an income
line) instead of a ledger. The note stays a plain note: the line's amount replaces that month's
value when it is only a forecast (not marked paid, no rows for the month yet) and is added to it
otherwise, the month is marked paid/received, and the line itself is appended to a `| Date | Note |
Amount |` table in the body — the same table a ledger uses — so the purchases behind the number stay
visible and a repeated import is recognised. Only a table with that exact header is rewritten; any
other table in the note is left alone.

A ledger of money **received** — what statement import writes for credits — adds `type: income`
beside its title and counts as income instead of spending. Without `type:` a ledger is spending, as
it always was.

A **transfer** is two ledgers, one in each account: a spending group here and an income group there, each
carrying `transfer: <the other account>` beside its title. Both are ordinary groups for every total and
balance; the key only lets statement import recognise the second side of the same money — a line of the
same day, amount and direction as a transfer row is already imported, whatever its note says.

### Statement lines that file themselves: `match:`

Any note — a ledger group or a plain bill — can list the statement descriptions that belong in it:

```yaml
title: Groceries
category: "[[groceries|Groceries]]"
match:
  - "Card Purchase Publix*"
  - "PIN Purchase Wal-Mart*"
  - "/^pin purchase (winn-dixie|aldi)/"
```

Each item is a **glob** over the whole description, ignoring case and runs of spaces: `*` is any run of
characters, `?` one character. `Card Purchase Publix*` takes lines that start that way; `*publix*`
takes any line that mentions it. An item **between slashes** is a regular expression, searched
anywhere in the description. Since `*` and `?` also match themselves, a description pasted as-is
always matches its own line.

On import, a line one of these matches arrives already filed under that note, with its kind and
category. The most specific pattern (most literal characters) wins; on a tie, the group used most
recently. A ledger group's patterns pool across its months; a plain bill's only count for its year.

Every imported line also **teaches** the note it lands in: the description up to the first part that
changes between purchases — a number, a code like `F319` or `It3qqlkc4`, a reference after `*` — then
`*`. `Card Purchase Publix #1899 5411 Palm Bay FL 32907 3914` teaches `Card Purchase Publix*`. A
pattern never takes a line of the same import filed elsewhere (the whole description is used then),
and nothing is learned from transfers or lines filed as notes of their own. The app only appends to
the list, so hand edits stay; `./gradlew :composeApp:seedPatterns -Pvault=… -Paccount=… [-Papply]`
fills the lists of an existing account from the lines its notes already hold.

The Home screen shows the account **balance = opening balance + income received − everything paid**
for the year (a checkbook: only settled months move the figure), and can set the opening balance in
place.

## Changing the vault folder

Picking another folder in Settings asks what happens to the current files. **Move** carries the app's
notes (account folders, their root metadata notes and `categories/`) into the new folder, never
overwriting: a clashing file stops the move before anything changes, except a category the new folder
already defines, which wins. Other folders and non-Markdown files stay put. **Use the new folder
only** (offered when it already holds MdMoney data) leaves the old files untouched. Either way the
cache is emptied, so two vaults never show up mixed. **Reload data from files** does the same
re-read on demand.

## Navigation & performance

Opening an account lands on a **bottom-tab shell**: **Home** (balance + this month's lines to check
off / edit, grouped into **income**, **recurring**, and **one-off** sections each carrying its own
month total, plus add-one-off-expense and add-income actions), **Annual** (the full yearly
grid, with income and expenses totalled in separate sections and reconciled by a net row),
**Reports**, and **Settings**.

**Reports** answers where the money went: every category of the year, heaviest first, with its share
of the total. Opening one shows its description, a chart of the twelve months, and every expense and
ledger filed under it — a ledger row opening the purchases behind its total. Income is excluded, since
a category collects spending and charting a salary among the bills it pays would sum two different
things. Money with no category is reported as its own row rather than dropped.

Reads are served from a small **SQLite cache** (`androidx.sqlite:sqlite-bundled`, hand-written SQL in
`data/CacheDb.kt`) so screens paint instantly and aggregations run as `SUM(...)` queries. Markdown
files remain the source of truth: an account is loaded from cache first, then re-synced from disk in
the background, and every edit is written to the cache immediately and flushed to its `.md` file
asynchronously.

## Project layout

```
composeApp/
  src/commonMain/    domain models, markdown parser/mapper, SQLite cache, repository, Compose UI, i18n (pt/en/es)
  src/jvmMain/        desktop entry point + java.io.File storage (Swing folder picker)
  src/androidMain/    Android host + SAF (DocumentFile) storage
  src/iosMain/        iOS entry point + UIDocumentPicker + security-scoped-bookmark storage
  src/commonTest/     frontmatter round-trip tests
  src/jvmTest/        end-to-end test over the real nubank/ files
iosApp/               SwiftUI host consuming the ComposeApp framework
scripts/import_regions.py   one-time xlsx → Markdown importer for the Regions account
scripts/GenerateIcons.java  builds every platform's app icon from icon/*.svg
icon/                 app icon source artwork (light + dark SVG)
nubank/               sample account data (existing Obsidian vault folder)
```

The storage layer is the only platform-specific code, behind the `VaultStorage` interface.

## Running

- **Desktop:** `./gradlew :composeApp:run` — pick your vault folder on first launch.
- **Android:** open in Android Studio and run the `composeApp` configuration, or
  `./gradlew :composeApp:installDebug`.
- **iOS:** open `iosApp/iosApp.xcodeproj` in Xcode and run (the build embeds the Kotlin framework).
- **Tests:** `./gradlew :composeApp:jvmTest`
- **Windows installer:** `./gradlew :composeApp:windowsExe` → `composeApp/build/windows/MdMoney-<version>.exe`.
  The plugin downloads the WiX Toolset on first run. The version must stay above 1.26.0, which is
  what 0.26.0 was packaged as; `upgradeUuid` is pinned so a newer installer upgrades in place.
  It installs per user (`%LocalAppData%\Programs`, no admin rights).
- **Desktop with hot reload:** `./gradlew :composeApp:hotRunJvm --auto` — edits to composables land in the
  running window. This one needs a **JetBrains Runtime**, since redefining a class in a live JVM is a
  JBR feature; `compose.reload.jbr.autoProvisioningEnabled` in `gradle.properties` lets the plugin
  download JBR 21 on first run rather than failing on a machine that only has a plain JDK.

Everything JVM-flavoured — desktop, Android and the tests — is built with **JDK 25** (Gradle 9.2), declared as a
Gradle toolchain in `composeApp/build.gradle.kts`, so the JDK that happens to run Gradle doesn't
change the output. `gradle/gradle-daemon-jvm.properties` asks for the same JDK for the daemon
itself; Gradle provisions it if the machine doesn't have one.

## Migrating a vault to the current format

Gives every category a note and rewrites `category:`/`account:` as links to them:

```
./gradlew :composeApp:migrateVault -Pvault=/path/to/vault          # preview: writes nothing
./gradlew :composeApp:migrateVault -Pvault=/path/to/vault -Papply  # write
```

It previews by default and never defaults the path, because a task that rewrites a whole vault should
have to be told which one. It owns no formatting of its own — each note is read with the app's reader
and written straight back with the app's writer, so a migrated note is by construction one the app
would have written itself, and the usual guarantees (unknown keys, prose, untouched amounts) hold. It
is idempotent: a link that already resolves is left as written, so a second run changes nothing and a
title you tuned in Obsidian is never stamped over.

## Versioning & release notes

The app follows [SemVer](https://semver.org/), starting at **0.1.0**. `mdmoney.version` in
`gradle.properties` is the single source of truth: Android's `versionName`/`versionCode`, the desktop
package, and the `AppVersion` shown at the bottom of Settings all derive from it. Release notes live
in [CHANGELOG.md](CHANGELOG.md), whose newest entry must match that version — `VersionTest` fails the
build if the two (or the iOS `MARKETING_VERSION`) drift apart. `CLAUDE.md` has the rules for bumping.

Because the vault is your own Markdown, a change to the on-disk format counts as **breaking**: a note
this app rewrites must stay readable by the Obsidian vault it came from.

## Importing the Regions spreadsheet

One-time conversion of `PalmBayHouse.xlsx` (sheets per year) into Markdown notes:

```
python3 scripts/import_regions.py /path/to/PalmBayHouse.xlsx /path/to/your/vault
```

It writes `<vault>/Regions/<title> - <year>.md` in the schema above and never overwrites existing
files. Requires `openpyxl` (`pip3 install --user openpyxl`).

## Importing a bank statement PDF (in the app)

**Home › Import statement** reads a bank statement or credit-card bill PDF into the open account:

1. The PDF's text is extracted per page (PDFBox on desktop and Android, PDFKit on iOS), sorted by
   position so a row's date, description and amount stay on one line.
2. Every line is taken apart deterministically (`StatementLines`): the amount it ends in, its date
   or the dated heading above it, the section it sits in, and the description left over.
3. A small language model running **on the device** (llama.cpp; Qwen2.5 1.5B or 3B, downloaded once
   from Settings › Statement import) sees each page with its amount lines numbered and answers, per
   line, whether it is a transaction plus its direction, kind and category. A GBNF grammar
   (`importer/StatementGrammar.kt`) fixes exactly one answer per numbered line and restricts `cat` to
   the vault's category slugs; the model writes no amounts, and a date only for a line that has none.
4. Fixed rules (`HeuristicStatementParser`) vote on the same lines. Agreement → the line is kept (the
   direction a sign or section prints beats the model's); disagreement → it is shown unticked and
   marked. Without a model the rules alone decide.
5. The period and currency are read from the text, a date printed without a year (`25 AGO`,
   `08/24`) takes it from the period, and the confident lines' totals are reconciled with what the
   statement prints.
6. You review, then ticked lines are written as ledger rows — spending into `<year> <Mon> -
   <category>.md`, credits into an income ledger — skipping any line the account already holds.

Models are stored in the app's own folder (`~/.mdmoney/models` on desktop), never in the vault. To
measure extraction on real statements without committing them:

```
./gradlew :composeApp:evalStatements -Pdir=/path/to/pdfs [-Pmodel=/path/to/model.gguf] [-Ptext]
```

Platform notes: Android ships the engine for arm64 only and needs the NDK (`ndkVersion` in
`composeApp/build.gradle.kts`) installed at build time for its C++ runtime libraries — without it the
APK builds without the engine. iOS links llama.cpp's official xcframework (downloaded and
checksum-verified by the build), which has no simulator slice, so the simulator uses the line parser.

## Importing a bank statement spreadsheet (script)

Turns a statement (`Date | Description | Category | Valor`) into **ledger notes** — one per month and
category, matching what the app writes:

```
python3 scripts/import_statement.py statement.xlsx /path/to/vault Regions [--dry-run]
```

The statement's `Category` becomes the group (the note's title and file name); `CATEGORY_SLUG` in the
script maps it to the category note that `category:` links to, and a category with no note yet gets
one, so no link it writes dangles. Dates are tolerated as date cells or `m/d/yyyy` text, and negative
amounts are stored positive.

Re-running merges rather than duplicating: rows already present are skipped, and the note is rewritten
through the same round-trip the app guarantees — unknown frontmatter keys stay where they are, prose
around the table survives, and a link title tuned in Obsidian is never stamped back over.

## Design

The UI follows the **Aldermoor** design system (bank theme) — ivory grounds, midnight-navy primary,
teal for income; Newsreader (serif titles), IBM Plex Sans (body), IBM Plex Mono (uppercase tracked
labels and numbers); near-square corners and hairline rules instead of
shadows. It is light-only by design. The three typefaces are bundled under
`composeApp/src/commonMain/composeResources/font/` (all OFL-licensed via Google Fonts). Tokens live
in `ui/theme/` (`Colors.kt`, `Type.kt`) and the reusable motifs (eyebrow, section band, index row,
buttons) in `ui/components/ReinoComponents.kt`.

The **app icon** — a brass coin on a balance scale — lives as two SVGs in `icon/` (light and dark).
Every platform's icon is generated from them and committed: Android's adaptive icon (dark under
night mode, plus a monochrome layer for themed icons), iOS's `AppIcon` with its dark appearance, and
the desktop window icon and `.ico`/`.icns`/`.png` packages. After editing an SVG, regenerate with
`java scripts/GenerateIcons.java` from the repo root (a JDK is all it needs).

## Language & number format

The UI ships in Portuguese, English, and Spanish. It defaults to the system language (falling back to
English) and can be changed in Settings.

Displayed amounts are always shown with two decimals; Settings lets you pick the **cents separator**
(dot `1234.50` or comma `1234,50`), defaulting to the dot. This is display-only — the markdown
frontmatter always stores amounts with a dot and no trailing zeros, so files stay portable.
