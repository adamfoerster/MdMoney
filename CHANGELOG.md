# Release notes

All notable changes to MdMoney live here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the version scheme is
[Semantic Versioning](https://semver.org/). Because the vault is the user's own Markdown, treat
**anything that changes the on-disk format as breaking** — a note this app rewrites must stay
readable by the Obsidian vault it came from.

The version in `gradle.properties` is the single source of truth; the top entry here must match it
(`VersionTest` fails the build otherwise). Put day-to-day work under **Unreleased** and rename that
heading when you cut a release.

## [Unreleased]

## [1.27.4] — 2026-12-30

### Fixed

- The app icon no longer has a thin square outline around the scale on iOS, macOS, Windows and Linux.
  Android never showed it.

## [1.27.3] — 2026-12-29

### Fixed

- The iOS app builds again.

## [1.27.2] — 2026-12-29

### Fixed

- A note that exists but cannot be read is no longer treated as missing and written over.
- A change that cannot be written or deleted now shows a message instead of looking saved.
- Moving a purchase between groups or out of one no longer loses it when a write fails halfway.

## [1.27.1] — 2026-12-23

### Fixed

- Statement import no longer counts a bill twice. A line filed under a recurring item now replaces
  the month's forecast; it is still added when the month is already marked paid or already holds an
  imported line.

## [1.27.0] — 2026-12-23

### Added

- **Changing the vault folder now asks what to do with your files.** *Move files* carries accounts,
  entries, account settings and categories to the new folder; nothing there is overwritten (a
  clashing file stops the move before anything changes), and unrelated notes and attachments stay
  where they are. *Use new folder only*, offered when that folder already holds MdMoney data, loads it
  and leaves the old files untouched.
- **Reload data from files**, a button in Settings, re-reads everything from the vault.

### Fixed

- Data from the previous vault no longer shows up mixed with the new one after changing folders.

## [0.26.0] — 2026-11-25

### Changed
- **A one-off expense has a new screen.** The amount comes first and large, the save button shows what you are saving, and the date is a tap: Today, Yesterday, or any day of the month from a calendar instead of typing `YYYYMMDD`. Your groups are chips (the first four, then "See all"), with a line naming the file the purchase goes into, and the category opens the same picker as the expense editor. Transfers are a switch at the bottom.

## [0.25.0] — 2026-11-20

### Changed
- **The Windows installer installs just for you.** It now puts MdMoney under `%LocalAppData%\Programs` and asks for no administrator rights, instead of installing for every user under Program Files. A copy installed by an earlier all-users installer is not moved: uninstall it from Windows Settings once, then install again.

## [0.24.1] � 2026-11-20

### Fixed
- **Re-importing a month from another file type no longer doubles it.** A statement line was recognised as already in the vault only when its note matched word for word, so an OFX import over a PDF import of the same month (`Pix - NAME - CNPJ - BANK�` against `Pix NAME`) wrote every line a second time. Lines now count as the same when the day and amount agree and one note is the beginning of the other, ignoring the ` - ` separators; each vault row still covers a single line, so two genuine identical purchases are not merged.

## [0.24.0] — 2026-11-20

### Added
- **Statement import reads OFX files.** The file picker now accepts `.ofx` as well as PDF. An OFX statement is read exactly — date, signed amount and description of every line come straight from the file, with no model or guessing — and the statement period and currency are taken from it. Lines go through the same review, duplicate check and `match:` filing as a PDF. Both OFX 1.x (SGML) and 2.x (XML) are understood, in UTF-8 or Windows-1252.

## [0.23.0] — 2026-11-19

### Added
- **Statement import learns where lines go.** Any note — a monthly group or a plain bill — can carry a `match:` list of the statement descriptions that belong in it. On import, a line that one of them matches arrives already filed: under that group or bill, with its kind and category. The most specific pattern wins (the one with the most literal characters); on a tie, the group used most recently. A ledger group's patterns pool across its months, and a plain bill's count for its own year.
- **Patterns are learned as you import.** Each imported line teaches the note it lands in a pattern for lines like it — the description up to the first part that changes between purchases (store number, category code, city and ZIP, a reference after `*`), then `*`: `Card Purchase Publix #1899 5411 Palm Bay…` teaches `Card Purchase Publix*`. A pattern never takes a line of the same import that you filed elsewhere; then the whole description is used. Transfers and lines filed as notes of their own teach nothing.
- **Pattern format.** Each item is a glob over the whole description, ignoring case and runs of spaces: `*` is any run of characters, `?` one character (`*publix*` = contains). An item between slashes is a regular expression searched anywhere, for what a glob can't say: `/^pin purchase (wal-mart|walmart)/`. Edit them freely in Obsidian; the app only ever appends.
- **`seedPatterns` task.** `./gradlew :composeApp:seedPatterns -Pvault=<path> -Paccount=<folder> [-Papply]` fills an account's `match:` lists from the lines its notes already hold, by the same rule, so the next import benefits at once. Previews unless `-Papply`.

### Format
- New optional `match:` key (a YAML list) in expense and ledger notes. Notes without it read exactly as before, and every existing key and the body are kept when it is added.

## [0.22.1] � 2026-11-19

### Fixed
- **Home listed every month's income groups in every month.** An income ledger (the `Received` group statement import writes, one per month) showed up under each month of the year, empty everywhere but its own � so July looked like it held several duplicate `Received` lines. Income ledgers now follow the same rule as spending ones: they appear only in their own month. Plain income notes (a salary entered per month) still show every month. No vault format changes.

## [0.22.0] — 2026-11-19

### Added
- **Pick a period on Home.** Tapping the month's name opens a picker with two modes: a list of up to 12 months (any months, across years, from a year grid) or a first and last day on a calendar. Home then shows the balance at the start of the period and at its end, and each line as the total of everything it came to inside the period (bills count whether or not they are paid yet; the balance still counts only what is paid or received). Periods are read-only; the ✕ on the left (or *Back to one month* in the picker) returns to a single month, and the arrows work as before there.
- **How days work.** The vault stores plain notes by month, so a note's month counts as its 1st; a ledger purchase counts on its own day. A day range can therefore cut a ledger's month in two, while a bill dated for a month counts only if the range reaches that month's 1st. For a hand-picked list, months left out still count towards the balance — they just stay out of the lines. No vault format changes.

## [0.21.0] — 2026-11-19

### Added
- **Balance at the start and end of each month.** Under the month stepper, Home shows where the account's balance stands when the month begins and when it ends. It follows the same checkbook rule as the account balance — only bills marked paid and income marked received have moved money — so each month starts where the previous one ended and December's end is the account balance. Shown once the year has an opening balance; no vault format changes.

## [0.20.0] — 2026-11-09

### Added
- **Transfers between accounts.** The add-one-off sheet gains a *Transfer* toggle: pick the destination account and the amount (its sign is ignored) and the money leaves the open account and arrives in the other. Each side is an ordinary ledger note — a spending group "Transfer to X" here, an income group "Transfer from Y" there — so no vault format changes and both balances move at once.
- **Transfers in statement import.** A line's *kind* picker gains **Transfer**: choose the account on the other side and the line is filed there too — spent here, received there (or the reverse for a credit). The groups carry a new optional `transfer: <account>` key naming the other side; notes without it read exactly as before.
- **The other side of a transfer is never imported twice.** A statement line that matches a transfer row the vault already holds — same day, same amount, same direction, whatever the note says — is shown as *already imported*, so importing B's statement after A's doesn't duplicate the money. Going the other way, a transfer line whose mirror the destination already has (same day, amount, opposite direction) is not written there again.

## [0.19.2] � 2026-11-06

### Changed
- **The build runs on JDK 25.** Gradle moved from 8.13 to 9.2.1 and the Android Gradle Plugin from 8.9.2 to 8.13.2; the toolchain (and the Gradle daemon) now ask for JDK 25, and the desktop target emits JDK 25 bytecode. Android still targets Java 21 bytecode, API 35, minimum 26. Nothing about the app or the vault format changes.

## [0.19.1] — 2026-11-05

### Changed
- **Desktop file pickers are now the system's own.** Choosing a PDF, a model file or the vault folder opens the native dialog on Windows and macOS instead of the old Java one. On Windows the vault *folder* picker still uses the classic Java dialog (now in the Windows look), since Java has no native folder dialog there. No vault format changed.


## [0.19.0] — 2026-11-05

### Changed
- **Import review: file each line by kind of entry.** Under every line, the two dropdowns are now *kind* and *item*. The first opens a dialog to choose **income**, **one-off expense** or **recurring (fixed or variable)** — money received only offers income, money spent the other three — or *By category* to keep the old behaviour. Picking a kind opens the list of that kind's items in the account, with search, and a **New item** button (or *Create "…"* while typing) to make one; the second button then changes the item, and the first changes the kind. A new one-off or income item becomes a group as before; a new recurring item is created as a note of that type, shared by every line you file under it. One-offs also offer *No group (own note)*. No vault format changed.
- **New category / New item** buttons are always active. *New category* with nothing typed puts the cursor in the name field. *New item* opens a short form: the **name** (starting from the line's description) and, for a **recurring fixed** bill, its **amount** (starting from the line's) and whether it repeats **every month or only some months**. The month the line belongs to keeps the amount actually charged. Variable, one-off and income items only ask for the name.
- **The import's closing screen is redesigned**: a success header (*Statement imported — N entries saved to M items of the account*), the file with its period and currency, the money in and out of what was imported, and *Where they went* — each item with its kind, months and entries. Actions: *View account*, *Import another*, *Home* (and ✕ to leave).
- With *By category* selected, the second button is the category picker (as before); with any other kind it is that kind's item picker.

## [0.18.0] — 2026-11-05

### Added
- **Import history.** Every statement you import is now remembered in the account's own note, so you can tell which files already came in. The start of the import screen lists the *Recent imports* (file name, the period the statement covers, the day it was imported and how many lines it added), and the review warns when a file with the same name was imported before. The list keeps the 20 latest; importing the same file name again replaces its entry. In the vault it is an `imports:` list in `<Account>.md` — a new key older versions simply preserve, so existing vaults read as before.

### Changed
- **The import start screen is redesigned**: a large *Choose a PDF* area, the privacy note, the reader in use (tap to change it in Settings) and a short *How it works*.

## [0.17.0] — 2026-11-05

### Added
- **New account dialog, redesigned.** Creating an account now opens a bottom sheet: the account name, the currency as cards (Real, Dollar, Euro, None, or a custom symbol you type) and an optional **opening balance** with an *In credit* / *Overdrawn* toggle, so a new account can start with its balance already set for the current year. Leaving the balance blank keeps the old behaviour (set it later from Home). No change to the vault format.

## [0.16.0] — 2026-10-27

### Added
- **Move a purchase from a one-off group to another expense.** The group's detail now has an edit (pencil) button; in edit mode, tapping an entry offers *Move to another expense*, *Edit entry* and *Delete entry*. Moving goes to another one-off group of the month (picked from a searchable list, or a new one created with the entry) or to a recurring expense. When the recurring expense already has a value in that month you choose to **replace** it with the entry or **add** the entry to it; the month is marked paid, and the purchase stays as a row in the note's body so importing the same statement again does not bring it back. In edit mode the group's category is also a button that opens the category picker (search, most used, new category). The group's name is editable too: renaming moves the note to its new file name with everything in it kept, and a name another group of the month already has is refused. No change to the vault format.

### Changed
- The entry editor no longer carries the move-to-group chips (they moved to the new flow); *Take out of the group* stays there.

## [0.15.1] — 2026-10-27

### Fixed
- A one-off group with no entries no longer shows in its month's screen; it appears once it has at least one entry. No change to the vault format.

## [0.15.0] — 2026-10-26

### Added
- **Statement import uses the full category picker** on each line: search, most-used chips and "New category", the same one as in the new-expense form. A category created there is added to the vault's `categories/` folder on import.

## [0.14.1] — 2026-10-26

### Changed
- The new one-off expense form no longer has a month picker: the amount goes into the month you are viewing (an existing one-off keeps its month).

## [0.14.0] — 2026-10-25

### Changed
- The Annual tab is now a month strip (what each month spent) with the selected month's net, income and expenses below it, replacing the twelve-column grid. The strip ends with a Total item that shows each line's total over the year. Tap a line to edit it or open its ledger. No change to the vault format.

## [0.14.0] — 2026-10-26

### Changed
- **New / edit expense redesigned**: name, a category button that opens a full category picker (search or create, most-used chips, all categories), the four kinds as radio cards, and a fields section that follows the kind. A fixed bill now chooses the months it repeats in (whole year or picked months, with the year's total), so it can start mid-year; a one-off asks for its amount and month. The old free-text "period" field is gone from the form, but a note's `period:` is kept as written. No change to the vault format.

## [0.13.1] — 2026-10-25

### Fixed
- The gear icon in the navigation bar (and the calendar and eye icons) drew only half its shape, because the icon parser misread arc flags written without spaces.

## [0.13.0] — 2026-10-25

### Changed
- **Accounts screen redesigned**: each account is a card with an initial avatar, its balance and the month's recurring bills left to pay (amber when something is due, green when all paid). A variable bill still without an amount asks for it right there and can only be paid once it has one. The bottom navigation now uses line icons with sentence-case labels, and also shows on the accounts screen (Annual and Reports wait for an open account). No change to the vault format.

## [0.12.0] — 2026-10-25

### Added
- **The accounts list shows each account's current balance** and a collapsible list of the month's recurring bills not yet marked paid, with their total. Each bill has a check to mark it paid — amounts can't be edited from there.
- **"Hide amounts" toggle** on the accounts list masks the balances and the recurring amounts. The choice is remembered. No change to the vault format.

## [0.11.1] — 2026-10-25

### Changed
- Statement import review redesigned: In/Out totals in a card, each line as its own card, and the import button pinned at the bottom. Home (account), the expense-group sheet and Settings get the same treatment: cards for each section, a dark month switcher, action tiles, and a dark total card in the group sheet. No change to behaviour or the vault format.

## [0.11.0] — 2026-10-25

### Changed
- Visual refresh with the Aldermoor design system (bank theme): ivory grounds, midnight-navy primary, teal for income, hairline borders and slightly softer corners, with Newsreader and IBM Plex Sans replacing Spectral and Hanken Grotesk. No change to the vault format.

## [0.10.0] — 2026-10-21

### Added

- **Move a purchase into or out of a group.** In a group's purchase list, opening an entry now offers
  the month's other groups (or a new one) to move it to, and "no group" to take it out as a note of
  its own. Editing a plain one-off expense offers the reverse: fold it into one of its month's
  groups. A note is only folded in when that loses nothing — a single-month one-off with no prose or
  properties of its own — otherwise it is left untouched and the app says why. The date of a purchase
  taken out is kept in a table in the new note, so it is still recognised as already imported.
- **Statement review can file a line under "no group"**, importing it as a note of its own instead of
  a row in a group. The group picker is now always shown on each line.

## [0.9.0] — 2026-10-12

### Changed

- **"Review amounts" is always available on the statement review screen**, not only when the
  totals differ: matching totals don't prove every line is right (two errors can cancel out, and many
  statements print no total at all). The warning above it still appears only when they disagree.

### Fixed

- **Cancelled transactions are no longer imported as spending.** A line the statement marks
  cancelled or declined — with the status on the line below it, as Nomad prints `Cancelado`, or at
  the end of the line — is now shown unticked, marked "cancelled on the statement", and left out of
  the totals. The model can't overrule it.
- **A total the statement doesn't print is no longer believed.** The model could report one
  transaction's amount as a printed total (on a statement with no total of credits it offered a
  purchase's), which made the totals "differ" for no reason. A total now has to appear outside the
  transaction lines.
- **Amounts corrected on the "Review amounts" screen are kept when you go back.** Leaving by the
  back arrow without pressing ✓ used to drop the amount just typed. Amounts written with thousands
  separators (`1.234,56`) are now understood instead of being put back.
- **0 is a valid correction.** Typing 0 says the line never happened: it is unticked, can't be
  ticked while it stays 0, and drops out of the totals. It used to be silently put back.

## [0.8.1] — 2026-09-29

### Fixed

- **The new/edit expense sheet offers the existing categories.** Its Category field only took
  typed text; the vault's categories now sit beneath it as chips, as they already did when recording
  a one-off purchase. Typing a new name still creates a category.

## [0.8.0] — 2026-09-29

### Added

- **Check the amounts against the PDF when the totals disagree.** When a total the statement prints
  doesn't match the lines read from it, the review screen offers "Review amounts". It opens the PDF
  itself — pinch or Ctrl+wheel to zoom, drag to move around, arrows to change page — with one line at
  a time in a bar below it, on the page that line was read from. If its amount is wrong, type the
  right one; ✓ moves on to the next line, and the back button returns to the review list with every
  correction kept. The totals in the bar are recomputed as you go, so you can see when they match.

## [0.7.0] — 2026-09-29

### Added

- **Pick a group for each imported line.** Beside the category, every line on the statement review
  screen now has a "Group" menu listing what the chosen account already has (read from the vault, so
  it works for any account): its one-off groups, its recurring bills and — for money received — its
  income lines. Filing a line under a recurring or income note adds its amount to that note's month
  (marking it paid/received) and keeps the lines in a `Date | Note | Amount` table in the note's body,
  which is also how re-importing the same statement is recognised and skipped. Other frontmatter keys
  and prose in the note are untouched. Filing under a one-off group puts the line in that group's
  note for its month instead of the one its category implies. "By category" (the default) keeps the
  old behaviour, and money received without a pick still goes to the default income note.

## [0.6.1] — 2026-09-29

### Fixed

- **Chip rows (categories, groups, accounts, currencies) now scroll with a desktop mouse wheel.**
  They only answered touch and Shift+wheel, so on desktop the categories past the edge were
  unreachable.

## [0.6.0] — 2026-09-28

### Added

- **Import a bank statement or card bill straight from its PDF.** "Import statement" on Home picks a
  PDF, reads every transaction out of it on the device, and lays them out for review before anything
  is written: each line can be ticked, renamed and given a category, and the extracted totals are set
  beside the ones the statement prints ("Out: 3,338.99 · statement says 3,338.99 — matches"), which is
  how a missed or invented line shows. Spending and fees start ticked; money coming in, transfers and
  card-bill payments start unticked, since they are often money moving between your own accounts.
  Ticked lines land in the same ledger notes a one-off purchase does — one per month and category —
  and importing the same statement again adds nothing: a line the account already holds is marked
  "already imported", even if it was filed under another category since.
- **A small AI model reads the statements, offline.** Settings › Statement import downloads a model
  once (Light, 1.1 GB, or Accurate, 2.1 GB; checked against a pinned checksum) and llama.cpp runs it
  on the device on desktop, Android (arm64) and iPhone — the statement never leaves the machine. The
  model never writes an amount: every line that prints one is numbered, and the model only says,
  line by line, whether it is a transaction, which way the money went, its kind and its category
  (only among the vault's own categories) — a grammar fixes one answer per line, so it can't skip,
  repeat or invent lines. Amounts, dates and descriptions are read from the PDF's text. Built-in
  rules vote on every line too: where they and the model disagree, the line is shown unticked and
  marked, so a layout the rules don't know still surfaces what the model found, and a misreading
  costs a glance rather than a wrong entry. On desktop you can point it at a `.gguf` you already have.
  If a downloaded model can't run, the review screen says why instead of quietly using the rules
  alone. On Windows the engine's library lives in `~/.mdmoney/native` rather than the shared temp
  folder, where a copy held by another process used to stop it loading.
  Without a model (not downloaded, the iOS simulator, a non-arm64 Android device) a simple built-in
  parser does the reading, and the review screen says so.
- `./gradlew :composeApp:evalStatements -Pdir=<pdfs> [-Pmodel=<gguf>]` runs extraction over a folder
  of real statements and prints every line with the reconciliation — for judging a prompt or model
  change without putting personal statements in the repo.

### Changed

- **A ledger can now hold money received.** Imported credits go to a ledger note carrying
  `type: income` (e.g. `2026 Aug - Received.md`), which counts towards the balance as income. A
  ledger without `type:` is spending exactly as before, so existing vaults read unchanged — but an
  older version of the app would read an income ledger as spending.
- Android asks for the `INTERNET` permission, used only to download the model.

## [0.5.0] — 2026-09-25

### Added

- **MdMoney has its own icon on every platform** — a brass coin on a balance scale, in a light and a
  dark version. Android shows it as an adaptive icon that fits any launcher shape, turns dark in
  night mode and follows the wallpaper under Android 13+ themed icons; iOS uses the dark version for
  its dark home screen; the desktop window, the taskbar/Dock and the Windows, macOS and Linux
  installers all carry it. Before this, Android and iOS showed the system's placeholder and desktop a
  Java cup. The artwork lives in `icon/*.svg`, and `java scripts/GenerateIcons.java` rebuilds every
  platform's icon from it.

### Changed

- **The app is built with JDK 21.** Kotlin's `jvmTarget` and Android's `compileOptions` moved from 17
  to 21, and a Gradle `jvmToolchain(21)` now pins the JDK that compiles desktop, Android and the
  tests — so the build no longer depends on whichever JDK happens to launch Gradle. Nothing about the
  app or the vault format changes; Android still targets API 35 with a minimum of 26.
- **Hot reload runs again on a machine without a JetBrains Runtime.** `:composeApp:hotRunJvm` needs a
  JBR (class redefinition is a JBR feature) and asks for version 21; with only a plain JDK around it
  stopped at "Failed to find suitable JetBrains Runtime 21 installation". Its fallback, Gradle's own
  toolchain provisioning, can't fill that gap either — this build declares no toolchain download
  repository — so `compose.reload.jbr.autoProvisioningEnabled` now lets the plugin fetch the JBR
  itself, once, into Gradle's cache. Compilation is unaffected: it still runs on the toolchain JDK.

- **The bank-statement importer writes the current note format.** `scripts/import_statement.py` was
  still writing the plain-text `conta:`/`category:` of before links existed; it now writes
  `account: "[[nubank|Nubank]]"` and `category: "[[food|Alimentação]]"` like the app, and creates the
  `categories/` note for any category that doesn't have one yet, so no link it writes dangles. A
  re-import also stopped rebuilding the note from scratch: unknown frontmatter keys, prose around the
  table, and a link title tuned in Obsidian now survive it, as they do everywhere else. Nothing about
  the app itself changed, and notes imported by the old version keep reading exactly as they did.

## [0.4.1] — 2026-08-24

### Fixed

- **An account whose notes picked up a `month:` key shows all twelve months again.** A template
  applied over a folder in Obsidian can stamp `month:` (and a checklist body) onto every note it
  touches — and `month:` was the single thing that told a one-off group apart from a yearly bill. So
  each stamped bill was read as that month's group of purchases, its total taken from a table that
  isn't there: the whole year collapsed into one R$ 0,00 line in the stamped month, and every other
  month of the account came up empty. A note that carries monthly amounts (`jan:` … `dec:`, or their
  paid flags) is now read as the bill it is, whatever else its frontmatter says; a real group keeps
  its money in its table and is unaffected. Nothing is rewritten — the stray key stays in the file,
  it just no longer decides what the note is.

### Added

- **Each account has a currency.** Pick one when creating an account, or later from the **Edit account**
  button beside the balance on the account's home page — Real (R$), Euro (€), Dollar ($), or a custom
  symbol you type. The symbol is then prefixed onto every figure the account shows: balances, month
  cells, ledgers, reports, and the amount fields you type into. It lives in the account's root note as
  a `currency:` key (a preset stored as its code, a custom one as the raw symbol); an account without
  the key shows plain numbers exactly as before, so older vaults read unchanged.
- **Rename an account.** The same **Edit account** dialog sets the account's display title, which now
  heads its home page. It's stored as `title:` in the root note; the folder name stays the account's
  identity, so renaming the title never strands a file.
- **Edit a purchase inside a group.** Tapping any row of a group's ledger now opens it for editing —
  its date, note and amount — or removal, instead of only offering the strike-through. The note's
  table and total are rewritten to match, and the other rows are left exactly as they were.

### Fixed

- **You can add a purchase to a group again.** The "add entry" button on a group's ledger opened the
  one-off sheet without closing the ledger, so the two modal sheets stacked and the ledger — drawn
  last — covered the sheet completely; the button looked dead. Opening the sheet now dismisses the
  ledger, defaults the purchase to the ledger's own month rather than the month Home happens to show,
  and saving returns you to the group with the new row already in it.
- **The one-off sheet's Save button is reachable.** The sheet's fields, category chips and button
  added up to more than a phone screen's height, and with nothing to scroll the Save button was
  simply clipped off the bottom — there appeared to be no way to confirm the purchase. The sheet now
  scrolls, like the ledger it came from.
- **The Settings screen scrolls.** Its sections ran past a short screen with nothing to scroll, so
  the vault section and version were clipped off the bottom. It scrolls now.

## [0.3.1] — 2026-07-15

### Fixed

- **Home's lines now hold a column.** Every figure sits in one fixed, right-aligned money column, so
  a typed amount and a printed one land on the same edge instead of drifting apart, and each block's
  subtotal sits directly over its own figures. A month with no value reads `—` rather than `·`.
- **Titles no longer shift with the kind of line.** Material's checkbox quietly drops its touch
  target when it has no callback, so read-only rows — ledgers, whose money is already spent — were
  indenting several pixels less than the rest of the list. The brand's own checkbox is a square
  hairline mark that fills brass with a ✓ (the design system's `TaskList`), and it occupies the same
  width whether or not it can be toggled.
- **Editable amounts are the design system's field**, not a Material box: no border, a dashed rule
  beneath, brass-tinted on hover, and on focus a `paper-deep` ground with the rule gone solid brass.
  The dash is meaning rather than decoration — the design system prints a legend for it ("campo
  editável") — so only a line you can actually type into carries one, and a fixed bill, a one-off or
  a ledger's sum reads as plain figures.

## [0.3.0] — 2026-07-15

Categories become real places in the vault instead of loose strings, and the Reports tab is built on
top of that.

### Added

- **A category is now a note of its own**, in the vault's new `categories/` folder, carrying a
  `title` and a `description`. Expenses and ledgers point at it with `category: "[[casa|Casa]]"`, so
  a category can be opened in Obsidian, described in prose, and shows the backlinks of everything
  filed under it. The folder is not an account, and the app doesn't list it as one.
- **`account:` on every expense and ledger**, likewise a link (`"[[nubank|Nubank]]"`) into the
  account's metadata note at the vault root. The account's identity is still its folder — the link
  only makes the relationship navigable.
- **The account note gained a `title`**, which is what the `account:` links display. Migration seeds
  it from what the notes already called the account, so a folder named `nubank` whose notes all said
  `conta: Nubank` still reads as "Nubank".
- **Reports is a real tab.** Every category of the year, heaviest first, with its share and its
  total; opening one shows its description, a chart of the twelve months, and every expense and
  ledger behind it — with a ledger row opening the purchases it sums. Money with no category is
  reported under "Sem categoria" rather than left out, because a report that hides money is worse
  than one with an unnamed row.
- **`./gradlew :composeApp:migrateVault -Pvault=<path> [-Papply]`** brings an existing vault up to
  this format. It previews by default, rewrites each note with the app's own writers rather than any
  formatting of its own, and is idempotent — a second run changes nothing.

### Changed

- **`category:` is read as a link, and a plain `category: casa` still means exactly what it always
  did** — a vault that is never migrated keeps working. The link's target is the category's identity;
  its title is read from the category's note, so renaming a category in Obsidian renames it
  everywhere without rewriting a single expense.
- **`conta:` is left exactly as written** and is no longer added to new notes, which carry `account:`
  instead. Nothing reads `conta:` any more; it stays because it is the user's text, and removing it
  is not something an app should do to a note it didn't write.
- The category field in the expense and one-off sheets now shows and accepts **titles**, resolving
  what you type onto an existing category rather than forking a second note meaning the same thing.

## [0.2.0] — 2026-07-15

Reviewed against the refreshed Reino Eterno design system, whose `Ledger` specimen gave the ledger a
shape to be held to.

### Changed

- **The ledger sheet is now laid out as the design system's `Ledger`**: a masthead closed by the
  heavy ink rule and counting its own entries (`03 LANÇAMENTOS`), mono column heads, and numbered
  rows — brass ordinal, serif description, mono meta, mono figure — separated by hairlines.
- **A ledger's total is carried by the brass band**, the system's signature motif, instead of a line
  of small brass text. Entry descriptions moved from sans to serif, the voice the system gives every
  row title.

### Fixed

- **Ledger entries showed their stored date** (`20260715`) rather than a readable one. They now read
  as mono meta in the app's language (`15 JUL`); the note's table keeps the sortable eight digits,
  since storage format is not display format. A date that isn't well-formed is shown as written
  rather than dropped.

### Fixed

- **Yearly bills vanished from Home.** A note typed `eventual` carries its amount in the one month
  it falls due, and Home listed a one-off only in a month it had a value in — so `Seguro residencial`
  (due in January) was invisible from February on, along with every other annual bill: Property Tax,
  the insurances, Ring, Jardinagem, HVAC Maintenance. What a month contains now turns on **ledger vs
  plain note**: a plain note is a plan for the year and shows every month, with or without a value
  there, while a ledger is the record of one month's purchases and still shows only in that month.
- Home's third section is now **Eventuais** ("One-off" / "Puntuales") rather than "Avulsos", because
  it holds planned yearly bills as well as already-spent purchases, and "avulso" means money already
  gone.

### Changed

- Home's month grouping moved out of the composable into `monthLines`, where it is covered by tests.

## [0.1.0] — 2026-07-15

First tagged version: the app as it stands after the initial build-out.

### Added

- **Markdown-as-database.** An account is a vault subfolder; each line item is one note whose
  frontmatter carries twelve monthly amounts plus `*-paid` flags. Unknown keys and the note body
  survive a round-trip, so Obsidian-side edits are never clobbered.
- **Four kinds of line item** over the same twelve slots: `eventual`, `recurring-fixed`,
  `recurring-variable`, and `income` (money in, whose `*-paid` reads as *received*). A note with no
  `type:` is read as an expense, so existing vaults are unaffected.
- **Ledger notes for one-off spending** — one note per account/month/group
  (`2026 Jul - Alimentação.md`) holding a `Date | Note | Amount` table whose `total` is recomputed
  from the rows, so a month of coffees is one file instead of thirty.
- **Home tab**: balance (opening balance + received − paid) and the month's lines grouped into
  income, recurring, and one-off sections, each with its own month total; check off bills or edit a
  variable amount in place.
- **Annual tab**: the yearly grid, with income and expenses totalled in separate sections and
  reconciled by a net row.
- **SQLite read cache** (`androidx.sqlite:sqlite-bundled`) so screens paint instantly and
  aggregations run as `SUM(...)`; Markdown stays authoritative and is written back asynchronously.
- **Reino Eterno design system** — parchment/ink/brass, bundled Spectral / Hanken Grotesk / IBM Plex
  Mono, square corners and hairline rules. Light-only by design.
- **Portuguese, English, and Spanish**, defaulting to the system language.
- **Cents separator** setting (dot or comma), defaulting to the dot. Display-only: files always store
  a dot, so the vault stays portable.
- Android, iOS, and desktop (JVM) targets over one `VaultStorage` interface — SAF on Android,
  security-scoped bookmarks on iOS, `java.io.File` on desktop.
- Importers: `scripts/import_regions.py` (spreadsheet → notes) and `scripts/import_statement.py`
  (bank statement → ledger notes, idempotent on re-run).


### Fixed

- **Accounts could paint empty.** The cache keyed notes on the `conta:` frontmatter while the app
  looks accounts up by folder name, so a folder `nubank` holding `conta: Nubank` hid every note in
  it. The folder is now the account's identity, and an existing `conta:` is preserved verbatim
  rather than restamped.
