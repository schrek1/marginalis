# Changelog

All notable changes to Marginalis. The format follows
[Keep a Changelog](https://keepachangelog.com); the build injects the
current version's section into the plugin's Marketplace change notes.
History before 0.1.19 lives in git tags.

## [Unreleased]

### Added

- Need more room for a long message? Drag a thread panel's right edge
  to widen it, up to the editor's width, and the message reflows to
  fit. The thread stays that wide when you close and reopen it, until
  the IDE restarts.
- Prefer to see a whole code line at once? Settings › Marginalis › Wrap
  long code lines in messages wraps them inside the thread panel instead
  of scrolling sideways. Off by default.
- Start a thread right from a merge-request or pull-request review diff:
  select the code you don't get, press Alt+Shift+M (or pick Add
  Marginalis Comment from the diff's context menu), and the draft opens
  in the diff. On removed code, the draft quotes the removed lines. The
  thread sits on your working copy, so when that code isn't there yet,
  the IDE asks you to check out the branch first.
- Navigate › Select In › Marginalis finds the thread on the caret's line
  in the tool window, from a file or a review diff, and the file when the
  line has none. A balloon says why when nothing can be selected, or when
  the filter had to reset to show the thread.
- *Select Opened Thread* can take a keyboard shortcut and is in Find
  Action.

### Fixed

- A thread on a line that code folding joins with the next ones (a
  short `if` shown on one line) opens from its gutter icon again: the
  panel shows right under the joined line, and your folds stay as they
  are.
- A message with code inside a quote or a list stays readable: the code
  scrolls sideways in its own box, and the text around it wraps to the
  panel instead of running past its edge.
- Your margin survives an IDE that stops in the middle of saving it:
  the saved threads are replaced in one step, never left half written.
- A thread near the end of a short file can be scrolled up past any
  toolbar floating at the bottom of the editor, so its last reply and the
  reply box are always reachable.
- Updating Marginalis no longer ends with "didn't unload fully, restart
  advised": the old version now leaves the IDE completely, so the new
  one runs without a restart.
- A conversation goes on after the code it points at was rewritten.
  A thread whose line is gone still shows whose move it is, your reply
  in it reaches your agent with the next Submit round, and a live
  thread stays live and wakes your agent at once. Before, such a thread
  fell silent: no arrow, no live mode, and your reply never reached the
  agent.

## [0.2.12] - 2026-12-18

### Added

- Group consecutive steps by file by default. A new setting in
  Settings › Tools › Marginalis turns "Group Consecutive Steps by File"
  on for every project that has not chosen yet, new projects and
  worktrees included. A project that flips the toggle keeps its own
  choice.
- A comment on a selection over several lines now covers the whole block: the agent reads every selected line, and a bar in the gutter marks the lines the thread is about.
- See everything in a file at once. A file with margin threads gets a
  Marginalis button in its editor tab row, with the file's thread count
  next to the icon; click it for every thread of the file in one list, from all walkthroughs, loose comments and
  resolved ones, by line with the resolved ones greyed out at the end.
  Type to filter, pick one to jump to it. The same list is in the
  editor's right-click menu and in Find Action.
- Walk a file's open threads without leaving the editor. Previous and
  Next arrows, on either side of the Marginalis button in one rounded group so
  they never blend in with the IDE's own arrows, take you to the open
  thread above or below the caret, in line order, and open it. They
  stop at the first and the last one, and you can give them shortcuts
  through Find Action.
- The button and its arrows work in diffs too. Open a commit, a pull
  request or your local changes as a diff, and the tab row counts the
  threads of the file the diff shows; the arrows and the list take you to
  a thread right there in the diff, at its line, side by side or unified.
  Move on to the next file of the diff and the count follows.
- A diff of your local changes in Unified view shows the thread icons
  in its gutter, as the side-by-side view does, and clicking one opens
  the thread there.
- Tidy the editor after a walkthrough in one go. Select several threads in
  the Margin tool window, right-click and choose Minimize: their panels
  close in every editor and only the gutter icons stay; panels already
  closed are skipped. Every row offers Minimize, for the thread or every
  thread beneath it; folder and file rows also offer Mark as Read. A
  right-click anywhere in a selection keeps it, and a selected folder or
  file counts every thread beneath it.
- Your threads stay put when the IDE switches Marginalis off right after
  opening a project, as Settings Sync can do on startup. Before, the
  saved threads of that project were wiped.
- Choose whether a file's thread count and arrows show beside the editor
  tabs. Settings › Tools › Marginalis turns them off when you want a
  quieter tab row. They need a 2026.1 or newer IDE, and they do not
  show yet when the editor tabs are placed on the left.
- Step past threads whose code is gone. Previous and Next Margin Thread
  in File skip orphaned threads by default, and a setting lets them stop
  there too.
- Count what still needs you. The count beside the editor tabs shows
  open threads only, and a setting counts every thread in the file
  instead.

### Changed

- A thread opens the way you left it. The messages you opened or folded
  and the Fold All or Expand All you chose come back when you return,
  for example to a walkthrough step you step back to. Replies you have
  not read still open, and a thread you never touched folds as before.
  Everything resets when the IDE restarts.

### Fixed

- Your saved threads are kept when the IDE switches Marginalis off right
  after opening a project, as Settings Sync can do on startup. Before,
  the saved threads of that project were wiped.
- The 12-hour clock on messages and walkthrough titles speaks the IDE's
  language. On a system set to another language, an English IDE now
  shows "6:14 PM" instead of the system's word for afternoon.
- A diff of your local changes in Unified view shows the thread icons
  in its gutter, as the side-by-side view does, and clicking one opens
  the thread there.
- A thread moves to Orphaned as soon as you delete its line. Before, it
  could stay under Open until something else refreshed the list.
- A narrow Marginalis tool window keeps its title and every header
  button. Comment on Project, Walkthrough Layout, Expand, Collapse, Select
  Opened Thread, Make every open thread live, Stop agents, Resolve All and
  Delete All moved into the window's ⋮ menu; the step arrows, Filter and
  Submit round stay in the header.
- In a narrow thread panel, Reply and Agree always show in full; the
  "⌘⏎ submits" hint shortens first.

## [0.2.11] - 2026-11-14

Thanks to [@schrek1](https://github.com/schrek1) for the Margin tab choice, the plain-text fallback and the keep-open stepping in this release.

### Added

- Choose when the Margin tab shows. Keep it open as before, or show it
  only when there's something in it: a project opens without an empty
  tab, and the tab comes back behind your file when an agent starts a
  project thread. A tab you pin always stays. Set it under Project Tab
  in Settings › Tools › Marginalis.
- Choose what happens to the thread you leave when you step with Next,
  Previous, First or Last: fold it, so the code reads clean behind you,
  or keep it open, so every step you passed stays in view. This works in
  the editor and in pull or merge request reviews. Set it under *When
  stepping to another step* in Settings › Tools › Marginalis. Folding
  stays the default.

### Changed

- When you go to a thread whose file will not open, such as an OpenAPI
  spec whose preview fails to load, the file now opens as plain text,
  so you still see the thread and a walkthrough goes on. Only when
  plain text fails too do you get a message, and a walkthrough stays
  on your step.

## [0.2.10] - 2026-11-13

Thanks to [@schrek1](https://github.com/schrek1) for the unread marks, the Agree signals and the review diff work in this release.

### Added

- Mark a thread unread from its menu in the tool window. It waits for
  you like a new message until you return to it.
- Mark a thread read from the same menu, without opening it. A thread
  that is your move drops its ✉ in the tool window.
- Select several threads in the tool window to mark, resolve or delete
  them together.
- Threads you leave open in a diff, such as a pull or merge request
  review, stay open when the diff refreshes and open again when you come
  back to their file. Threads you closed or resolved stay closed.
- Walkthrough steps can now stay in a pull or merge request review
  when a step is in another file: the review moves to that file. This
  is experimental and off by default. Turn it on in Settings › Tools ›
  Marginalis.

### Changed

- Agreeing with an agent now shows 👍 on the thread, not ✈. An agreed
  thread no longer looks like it waits on a reply.
- The agent tells you what it does with your Agree: ⏳ while it works
  on the change, or no sign once the thread is yours to resolve.
- Agreed threads stay out of the agent's-move counts and the Awaiting
  Agent filter.
- In the tool window and the Margin tab's title, ✉ now marks only
  threads with something you have not read, so it points at what is
  new.
- A thread you have read but not answered stays yours. It remains in
  Awaiting You and in the Margin tab's "your move" count, its card
  keeps the ✉, and its file keeps the ✉ on its editor tab.
- Walkthrough steps stay in the diff you are reading when the step is
  in the file it shows. This includes a pull or merge request review
  whose branch is not checked out.

### Fixed

- A walkthrough keeps its place when the next step's file will not
  open, such as an OpenAPI spec whose preview fails to load. The step
  you are on stays open.
- When a thread's file cannot be shown, a message names the thread and
  the reason. A file that is gone from the project is covered too.

## [0.2.9] - 2026-11-11

Thanks to [@schrek1](https://github.com/schrek1) for the walkthrough layouts and the Margin tab sort in this release.

### Changed

- Walkthroughs now stand apart from ordinary comments. The Open list
  holds comments only, and each walkthrough keeps its steps together.
- Resolved and orphaned steps sit under their walkthrough, so a finished
  walkthrough reads as one group you can look back on.
- A walkthrough now reads in step order in the tool window, and each
  step names its file. A new Walkthrough Layout menu in the tool
  window's header switches to by folder or by file. Each project
  remembers its choice.
  - In step order, "Group Consecutive Steps by File" folds neighbouring
    steps in one file under that file.
- A walkthrough moves to Resolved as one group once every step is
  resolved. Reopen any step and the walkthrough returns.
- Right-click a walkthrough to resolve all of it in one step.
- Previous and Next on a comment move between comments and pass steps
  by. A comment's header reads "comment 3/12".
- You can tell a step from a comment at a glance. A step wears a
  signpost in the gutter, and each walkthrough has its own colour, shown
  as a line beside the mark and on the edge of the thread.
- A step's header names its walkthrough, as in "Tour (2/12)". The tool
  window uses the same name, and an unnamed walkthrough is called
  "Walkthrough".
- Resolving a comment with "Jump to the next thread after resolving" on
  opens the next open comment.
- The Margin tab now reads top to bottom, oldest thread first, the same
  way messages read inside a thread. A reply no longer makes a thread
  jump, and a walkthrough's steps read 1, 2, 3.
  - A Sort menu in the tab switches to newest first or to the previous
    most-recent-activity order. Each project remembers its choice.
  - A new thread you start, and threads that arrive while the list holds
    still, appear on the side the chosen order puts new threads.
  - Resting at the bottom of an oldest-first list, a new thread arriving
    there comes into view, as one arriving at the top does in the other
    orders.
- The ✉ envelope now shows only while a thread has a message you have
  not read. Once you read a reply, its envelope goes away in the
  Marginalis tool window, on its stripe button and in the Margin tab,
  so ✉ points at what is new. A thread you read but did not answer
  stays in "Awaiting You" and keeps its badge on the file's editor tab.
- A walkthrough in the Marginalis tool window now reads in step order, the
  way Next and Previous walk it. Steps in a row in the same file fold
  under that file, and steps in a row about the whole project under a
  Project node. The Guided Layout menu in the tool window header
  switches to the folder tree as before, or to one node per file, and
  each project remembers its choice.
- Agreeing with an agent no longer leaves the thread on the agent's
  move. The thread shows 👍 until the agent says what it does with it:
  ⏳ while it works on the agreed change, or no sign at all when there
  is nothing left to do and the thread is yours to resolve.
- A long thread stays folded as the conversation goes on: each new
  message folds the read ones before the latest two again, so the
  thread no longer grows round after round. While you are scrolled up
  reading the middle, or have expanded the whole thread, nothing folds.

### Removed

- The Marginalis tool window header no longer has *Select Opened Thread*.
  It guessed the thread from the caret, so with a walkthrough step open
  and the caret a line away it picked the file in Open instead of the
  step. To find the thread you are reading, press *Select in Marginalis*
  (⊕) in its own header: it always lands on that thread, a step in its
  Guided section.

### Fixed

- The Margin tab shows only when there is something in it. A project
  without project threads opens without it, and an agent's new project
  thread opens a closed tab behind the file you are reading. It no
  longer pins itself on a project's first open.
- The Margin tab's Sort menu no longer waits for a busy IDE, so it
  stops holding up the editor while the IDE is under load.
- The step you move to in a pull or merge request review stays open.
  The review rebuilds a file's view whenever its data refreshes, and that
  folded the thread you had just stepped to, leaving only its gutter icon;
  threads open in the review now open again with it.
- Updating Marginalis without restarting the IDE no longer logs an
  error while the tool window repaints during the update.
- The 12-hour clock on messages speaks the IDE's language. On a system
  set to another language, an English IDE now shows "6:14 PM" instead
  of the system's word for afternoon.
- Opening a project no longer freezes the IDE for up to 30 seconds
  while the Margin tab comes back. The tab now appears right away and
  finishes loading in the background.
- A thread's header stays readable in a narrow panel, such as one side of a
  review diff: the status text ends in "…" instead of running under the
  step buttons, and the buttons that don't fit move behind › at the end.
- Thread previews keep the names you wrote. A thread that mentions
  `legacy_helper` no longer reads "legacyhelper" in the tool window, the
  notification or the Margin tab; only the Markdown markers around words
  go.
- A walkthrough keeps its place when the next step's file won't open,
  such as an OpenAPI spec whose Swagger preview fails to load. The step
  you are on stays open, and a balloon names the step and the file it
  could not show.
- A walkthrough step in a file whose preview fails to load, such as an
  OpenAPI spec whose Swagger preview crashes, now opens in that file as
  plain text instead of stopping the walk. The file keeps opening as
  plain text until the IDE restarts. The balloon is left for a file the
  IDE won't keep open even so.

### Fixed

- Two walkthroughs with the same name, or none, no longer merge into
  one. When their titles match, each shows when it started.
- The tool window's step arrows keep your place. Resolving or filtering
  away the step you are on no longer sends Next back to the first step.
- With a filter on, the tool window's step arrows visit every open step,
  the same as the arrows in a thread's header.

## [0.2.8] - 2026-11-11

Thanks to [@schrek1](https://github.com/schrek1) for the fixes in this release.

### Changed

- Escape in a reply box now closes just the reply box: the thread stays
  open with your draft kept, and a second Escape folds the thread.

### Fixed

- The reply composer's send menu reads "Submit & send round" in full,
  instead of losing the ampersand to an underlined letter.
- The buttons in a thread's header no longer wait for a busy IDE, so
  they stop holding up the editor while the IDE is under load.
- Editing one of your messages no longer discards a reply you had
  started. Your unsent reply is back when you save or cancel the edit.
- On a line with several threads, choosing an open thread in the
  chooser folds it again, just as clicking the icon of a single thread
  does.
- A code block with lines wider than the thread scrolls sideways in its
  own pane, so its end is no longer cut off at the panel's edge.

## [0.2.7] - 2026-10-22

Thanks to [@schrek1](https://github.com/schrek1) for starting the long-thread work in this release.

### Added

- Long threads open folded to what matters. Messages you have read fold
  to one line with who wrote it and how it starts, while unread messages
  and the latest two stay open.
- Fold or open any single message with the arrow beside it.
- Long runs of folded messages tuck behind one link, so the whole thread
  fits on screen.
- Fold or expand the whole thread from its header, one step at a time,
  and step back to the usual view the same way.
- Choose how long threads open in Settings: every read message folded,
  only the long ones, or nothing at all.
- Keep a thread's first message open to see how it started. Turn it on
  in Settings.
- Agents now open each reply with a one-line summary, so a folded
  message still tells you where things stand. You can turn this off in
  Settings.

## [0.2.6] - 2026-10-21

Thanks to [@schrek1](https://github.com/schrek1) for the fixes in this release.

### Fixed

- Line breaks you type in a comment now show up after you send it: a
  single Enter inside a paragraph is a new line, and a second blank line
  between paragraphs stays an empty line instead of collapsing.
- Paragraphs and lists in a message get a small gap between them, so a
  long reply no longer reads as one dense block.
- A stalled IDE no longer blames Marginalis. While the IDE waited on
  other work, it reported "Cannot check provider" for the Margin tab.
- A thread whose code a rewrite removed now shows as orphaned right away,
  everywhere, and stops being live. Before, a reply that arrived after the
  rewrite could leave it open, pinned to whatever code took its old line.
- Updating or uninstalling Marginalis while the Margin tab is closed no
  longer reports an IDE error or asks you to restart.
- Opening a second project no longer reports an IDE error from
  Marginalis. Each project now keeps its own Margin tab.

## [0.2.5] - 2026-10-21

Thanks to [@schrek1](https://github.com/schrek1) for the features and fixes in this release.

### Added

- Make a whole project live with one click. The ⚡ in the Marginalis
  tool window makes every open thread live, so each Submit wakes the
  listening agent with that thread. Switch off any thread you want to keep for
  the next round. While the project is live, the Marginalis icon in the
  side bar carries a ⚡, so you always know. Your choice stays with the
  project, and Settings sets the default for projects you have not
  switched.
- See at a glance which threads are live. Each live thread's mark in the
  gutter carries a small ⚡, and a thread you switch off loses it.

### Fixed

- A thread you left open shows the agent's reply when you come back to
  it. A reply that arrived while its file, or the Margin tab, was in a
  background tab used to stay hidden until something else changed on
  the thread.
- The reply you are typing in the Margin tab stays where it is on
  screen, with your text and cursor, when other threads grow, move or
  are resolved, and when the agent answers in the same thread. A
  message you are editing stays put too, even while you check a file
  or work in a tool window. When the whole tab fits on screen, your
  reply shifts with the threads around it but stays in view. Scrolled
  down to read, the thread at the top of your view stays put; at the
  very top, new threads and replies still come into view.

## [0.2.4] - 2026-10-19

Thanks to [@schrek1](https://github.com/schrek1) for the features in this release.

### Added

- "Select in Marginalis" on a thread jumps straight to it in the
  Marginalis tool window.
- Select Opened Thread finds the thread on your line, in the editor or a
  pull request's diff, or else the file.
- Navigate › Select In takes you from a file to its threads in the
  Marginalis tool window.
- Expand and Collapse in the Marginalis tool window tame a long review
  one level at a time. Each press reaches one level further out from
  your selection: its folder, each folder that contains it, its section,
  then every section. The button names the level its next press acts on.

### Fixed

- Folds you make in the Marginalis tool window last. A reply or a
  filter change no longer opens the folders you folded, or folds the
  Resolved section you opened.

## [0.2.3] - 2026-10-16

Thanks to [@schrek1](https://github.com/schrek1) for the fixes and features in this release.

### Added

- Messages render GitHub-flavoured Markdown: tables, ~~strikethrough~~
  and task lists. A wide table scrolls sideways instead of squeezing the
  text around it, and plain web addresses are links.
- Thread icons now show in the gutter of a pull or merge request review
  diff too, and in any other diff that shows a file from a commit. Click
  one to open the thread right there in the diff.

### Fixed

- Marginalis now runs on 2025.2 versions of JetBrains IDEs. Until now those versions couldn't load
  it, even though the Marketplace listed them as supported.
- Walking through steps in the same file keeps you in the editor you are reading, a pull request's
  review diff included. Resolve, Previous and Next scroll to the step there instead of opening the
  file's regular editor tab.
- Zooming the editor with a thread open keeps the code where you were looking. It no longer jumps
  to the end of the thread.
- With several walkthroughs open, step numbers read cleanly: the section title names the walkthrough,
  and the number stands on its own.
- Stepping through the Marginalis tool window with Next and Previous no
  longer loses its place: the selection survives the tree refreshing,
  so the next press continues from the step you are on instead of the
  first one.
- In a Guided section, First, Previous, Next and Last Step in the tool
  window follow the step numbers, as the arrows in a thread's header do,
  instead of the folder-and-file order the tree shows them in.

## [0.2.2] - 2026-10-04

### Changed

- Conversations about the whole project now live in a Margin tab you can
  pin next to your code (#37). Plans, release notes and a pull request's
  conversation stay in one place you can return to.
  - The tab's title shows what waits on you: ✉ for your move, ✈ for the
    agent's, and simply "Margin" when nothing waits.
  - Threads that need you open expanded. The rest stay folded to their
    latest message, so you can scan them at a glance.
  - Unread messages are marked new until you read them.
  - Submit round and "+ New project thread" sit at the top of the tab,
    so you can keep the tool window closed.
  - The tab works as a home base. It tells you when replies wait for you
    in files, and one click takes you to the first.
  - A pull request's conversation from GitHub folds into one group
    instead of filling the tab.
  - Find (⌘F or Ctrl+F) narrows the tab to the threads that mention your search.
  - A pinned tab comes back after a restart, and a half-written reply
    is still there when you reopen the tab.
  - A walkthrough step about the whole project opens the tab at that
    thread.
- Your agents can keep listening across rounds (#38). Write your
  replies, submit them as one round, and the agent answers and waits
  for the next one without you asking again.
  - Submit round, formerly Hand Back, sends every reply you wrote this
    round.
  - Submit round is off while no agent listens, so no reply goes
    unheard. Replies you write meanwhile wait in their threads for the
    next round.
  - The composer's "Submit & send round" sends your reply and the
    round in one step.
  - Listening agents stop cleanly when you close the project.

### Added

- Make the Margin tab work the way you read, in Settings → Tools →
  Marginalis → Project Tab (#37).
  - Keep the list still while you read, with new threads waiting behind
    a pill, or let it follow the latest activity.
  - Choose whether a thread opens by itself when it becomes your move.
  - Choose what counts as read: a thread you can see, or only one you
    click into.
  - Turn off grouping to see each comment from a pull request as its
    own thread.
- See at a glance who is listening and who is working (#38). The tool
  window and the Margin tab show each agent's avatar, with a green dot
  while it listens and a spinner while it works on your round. Hover to
  see for how long.
  - An agent that answers a single round and then stops is marked
    one-shot.
- Stop any agent, or all of them, from the arrow beside Submit round
  (#38).

## [0.2.1] - 2026-10-02

### Added

- See who said what at a glance (#32). Whenever the speaker changes in
  a thread, a small picture of the author leads their message, and each
  thread in the Marginalis tool window shows the faces taking part.
  - Teammates and review bots appear with their GitHub pictures.
  - Anyone without a picture gets their initials in their own colour.
  - Agents carry a small mark, so you can tell them from people at a
    glance, even when several agents share the margin.
  - Give anyone a picture and a nickname in Settings → Tools →
    Marginalis → People, and set your own picture next to your name.
  - Nicknames now work for agents too.
  - The GitHub nicknames you already set carry over as they are.
  - Prefer nothing fetched from GitHub? Turn GitHub pictures off, and
    initials show instead.

## [0.2.0] - 2026-10-02

### Added

- Work through pull request reviews without leaving the editor (#33).
  Your agent brings a PR's review discussion into the margin, next to
  the code it is about, so you can decide what to do with each comment
  together.
  - Every comment keeps its author. Teammates, review bots and your own
    GitHub comments are each labelled as such, and one click opens the
    original comment on GitHub.
  - The PR conversation stays in order, grouped under its PR number.
  - Nothing goes back to GitHub. The margin is your working space;
    replying on the PR stays your decision.
  - Bringing the same PR in again adds only what is new. A new reply
    reopens a thread you had resolved, and a thread you removed from
    the margin stays removed.
  - Comments from GitHub wait quietly. They raise no notifications and
    never change whose move it is; a thread brought in from GitHub is
    yours to answer.
  - To see your own GitHub comments as yours, set your GitHub login in
    Settings → Tools → Marginalis.
  - Give teammates the names you know them by: map GitHub logins to
    nicknames in Settings → Tools → Marginalis.

### Fixed

- Margin messages are safer to open. Comments from GitHub, or from any
  other source, can no longer load remote images or open links other
  than web pages.
- A damaged entry in the margin's saved file no longer hides all your
  threads. Only that entry is skipped.
- Clicking a link to a line of code no longer reports an internal error
  in recent IDE versions.

## [0.1.30] - 2026-10-01

### Added

- Code links in margin messages (#27): a markdown link whose target is
  a project-relative path — `[Clabo.do_the_thing()](src/Clabo.kt#L42)`
  — opens the file in the editor on click, with the caret on the line;
  `#L42-L50` also selects the range, and no anchor opens the file. Agent-
  and user-written messages alike. A path that names no file, or a line
  past its end, shows the same warning balloon an unresolved `mg:`
  reference does. The guide's new Code links section teaches the format.
- FYI (#29): `fyi` joins the intents — a note that asks nothing, such
  as praise, context or a heads-up — marked with a slate "i" in the
  bubble. Agents may label what kind of fyi it is ("praise",
  "heads-up"), shown as a chip in the thread header. It is your move
  only until you have read it; then it leaves Awaiting You and the ✉
  goes, and a reply makes it an ordinary conversation again. It never
  holds up an agent's edits, takes no severity, and stays open as the
  record until you resolve it. The tool window filters to it.
- One-click Agree (#29). Agree sits beside "Reply…" when it's your
  turn — an agent spoke last, not to another agent. One click answers
  "Agreed." to that agent and passes the turn (✈); it shows in the
  thread as a single line, and agents read it as `agrees: true`.
- Live threads (#30): a Live toggle (⚡) in a thread's header turns
  that thread into a conversation. While it's on, each Submit (or
  Agree) wakes the agent you're answering with that thread alone — no
  Hand Back — and the header shows "Claude is listening" while it
  waits, pulsing "Claude is working…" from the wake until it replies.
  Turning Live on hands over anything the agent hasn't seen yet, and a
  thread you started goes to the agent that is waiting (with several
  waiting, @ the one you mean). Live is offered only while that agent
  is waiting, and ends when you switch it off, resolve the thread, its
  anchor is deleted, or you restart the IDE. Agents read the wake's new
  `reason` (`live` or `hand_back`); the guide's new Live threads
  section teaches it.

### Changed

- The thread header shows the intent's glyph instead of its word, for
  every intent (hover names it); blocker and nit stay words. Settings
  has a short legend of the glyphs. Tool window rows drop their intent
  and severity words: the row's mark already says both (a blocker
  carries the red badge, a nit's preview is greyed). A thread row's ✉ /
  ✈ moves from the end of the row to just after its mark, so a long
  preview no longer pushes it out of sight.

## [0.1.29] - 2026-09-28

### Changed

- One icon family from the plugin icon (#25). Gutter marks and tool
  window rows are brand-colored outline bubbles whose glyph and hue say
  the intent; file threads fold a corner, project threads peek an arc;
  resolved marks dim and orphaned ones sit in a dashed amber frame. Turn
  signals replace ● / ○: a violet envelope ✉ (your move) and a blue
  plane ✈ (the agent's) badge the file's own icon in editor tabs and the
  Project view — nothing trails the file name any more — and trail the
  tool window's file and thread rows. The stripe badge is the envelope
  (red still wins for an open blocker), and the tool window icon is a
  miniature of the plugin icon. The "N awaiting you" title count is gone
  for now: it counted every open thread owed, which didn't match the
  badges on screen — what to count is deferred to #26.

## [0.1.28] - 2026-09-28

### Added

- `GET comment_identities?project=` (#19): who is already in this
  margin, marking nothing seen — the user, every agent that wrote (name
  and id), and ids known only from read receipts (`name: null`), each
  with messages written, unread depth, and whether it is in a
  `comment_wait` right now. `project` is required when several are open.
  The guide's Identity section now says to list identities and reuse
  your role's before minting an `author_id`.
- `to` on `comment_add`, `comment_reply` and `comment_add_batch` items
  (#17): address a message to one `author_id`, or `user`; persisted per
  message and echoed in listings. Unaddressed stays a broadcast. In the
  reply composer, typing `@` opens a picker of the margin's agents, and
  addressed messages wear an @chip in the thread panel. The guide covers
  addressing roles, and the three-party etiquette: the completer
  resolves, the requester verifies via `status=resolved&updated_after=`,
  the user overrules.
- `comment_list?summary=true` (#20): survey a margin without consuming
  receipts — thread metadata only, no message bodies, marking nothing
  seen (`marked_seen: 0`). Each thread's `messages` becomes a count,
  with `unread` for the caller, `last_author`, and `awaiting` read for
  the caller's identity. Composes with every filter. The guide gains a
  first-contact recipe: `comment_identities` → summary survey → read
  deliberately, scoped by `file` or `awaiting=agent`.
- References (#23): `mg:` plus the first 8 characters of a thread or
  message id. "Copy Reference" on the thread panel's toolbar and beside
  each message puts one on the clipboard; `comment_list?ref=mg:…`
  resolves it to its thread, flagging the named message
  `referenced: true`, and answers an ambiguous prefix with a teaching
  400 listing each candidate's full `ref`. In rendered message bodies
  a reference outside code becomes a link that opens the thread,
  scrolled to the message it names. The guide teaches the format.

### Changed

- `awaiting` is computed for the calling identity (#17): a thread whose
  last message is addressed to another agent is theirs to answer, not
  yours; one addressed to `user` awaits the user.
- Hand back is targeted (#17): it wakes only the waiting agents that
  have something awaiting them; when no waiting agent has anything, all
  wake with an empty `awaiting`, which still ends the loop.

### Fixed

- The Hand Back button's tooltip names who is waiting ("Hand Back —
  Claude is waiting"), as 0.1.27 promised; it showed only "Hand Back".
- A project thread's window keeps itself current: replies, edits and
  resolution now show while it is open, instead of after reopening it,
  and deleting the thread elsewhere closes the window.
- A project thread's window scrolls: it opens at its natural height (up
  to a cap) and follows new messages while you are at the bottom, without
  pulling you back down if you scrolled up to read. It closes from its
  title bar, and an `mg:` reference into it now scrolls to the message.

## [0.1.27] - 2026-09-27

### Added

- Hand back (#24): "Hand Back" in the tool window and "Submit & hand
  back" on the composer tell every waiting agent it's their turn. Agents
  end a turn with `GET comment_wait?project=&since=&timeout=`, held
  without tying up a server thread until the next hand back (at once if
  one already happened after `since`) or the timeout — default one hour,
  capped at four — and answered with the `awaiting=agent` threads as the
  to-do list. `since` is the later of the newest `updated_at` and the
  last `handed_back_at` seen, so one click wakes an agent once;
  `comment_list` on a single project now reports that project's
  `handed_back_at` for a fresh session's opening cursor. The last hand
  back persists in `.idea/marginalis.json`.
  The gestures show who is listening: the Hand Back button (a paper
  plane) names the waiting agents in its tooltip and dims when none is, and "Submit & hand back" is
  offered only while one waits — both live as waits start and end.
  The guide teaches the end-of-turn wait, and that a hand back with
  nothing awaiting the agent ends the loop, as a timeout does; the README
  adds a Claude Code hook recipe for when no wait is armed.
- `comment_list?awaiting=agent|user` (#18): open threads whose last word
  is the other party's — `agent` lists what the agent still owes you,
  `user` what you owe it. Composes with every other filter; the guide's
  sweep now teaches that the awaiting set, not raw unread, is the debt.
  The tool window's "Awaiting You" lens gains its mirror, "Awaiting
  Agent".
- Project view shows the turn glyph beside file names with open threads
  (#4) — the editor tab's ● (you owe a reply) / ○ (the agent does), now
  visible for files that aren't open. One rule in core (`Turn`) feeds the
  tab, the Project view, and the tool window's dots.
- Code fences in the composer are colored while you type (#3): each
  fence's code runs through its language's own lexer, painted over the
  Markdown highlighting — the colors it will render with, before you
  submit. Rendered messages and the composer now share one fence parser.

## [0.1.26] - 2026-07-27

### Changed

- Marketplace listing description: onboarding an agent is now the second
  thing a visitor reads — the one-command skill install and the served
  guide URL, right after the hook. Metadata-only release; the plugin
  itself is 0.1.25's.

## [0.1.25] - 2026-07-27

First stable-channel release (#7).

### Added

- Thread intents (#14): an optional `intent` on `comment_add` —
  `finding`, `guidance` or `question` — saying what kind of response a
  thread wants, with anything else answered by a teaching 400 naming the
  vocabulary. Omitted stays the common case. It is fully independent of
  severity (a `guidance` `blocker` is a legitimate thing to say) and
  purely semantic in this version: resolution works identically for all
  of them, and the served guide teaches what resolving each one means —
  a finding by fixing, guidance by being followed in the new code, a
  question by an answer. `comment_list` gains an `intent=` filter and
  returns `intent` on threads that have one, which makes the motivating
  query cheap: all the open guidance for the file you are about to edit.
  In the IDE each intent has its own gutter glyph — an eye, a bulb, a
  question mark, shapes rather than colors — plus a chip in the tool
  window rows and the thread panel, and its own lens in the tool
  window's filter.
- `comment_add_batch` (#10): a review round's notes in one call. Each
  item is a whole `comment_add` payload — the full anchor ladder, mixed
  freely — judged on its own, so one stale anchor fails its own item and
  the rest still land. The envelope's `author_name`, `author_id` and
  `project` are defaults for every item; results come back in request
  order, each the shape the single call would have sent or `{error}`.
  Only a malformed envelope is an HTTP error.
- `comment_reanchor_all {file}` (#11): rescue every orphan on a file at
  once, the way a whole-file rewrite creates them. The content search
  runs server-side and widens to the whole file — after a rewrite the
  old line numbers mean nothing and the anchor text means everything —
  and answers per thread: re-anchored at line N, or still orphaned
  because the content is genuinely gone. A file with no orphans returns
  an empty list, not an error.
- `comment_list` gains `updated_after` and returns `updated_at` per
  thread (#13): a cursor for "what moved since my last sweep", including
  threads the user resolved while the agent was away. It moves on
  messages, resolve, reopen and rescue — deliberately not on reading a
  thread or on an anchor drifting with an edit, which would make it
  useless as a cursor. Persisted; files written before this carry no
  timestamp and derive one from their newest message.
- Listed threads carry `anchor_text` — the anchor line as it stands now,
  so a caller can tell "adjusted to new content" from "still exactly
  what I wrote" without re-reading the file (#13).
- Project-level threads (#16): omit `file` as well as `line` on
  `comment_add` and the thread is about the workspace itself — the
  convention nobody wrote down, the decision still owed — with no path,
  no line, and nothing that can ever orphan. They lead the reading order
  everywhere: first in `comment_list`, and above the file nodes in a
  "Project" section of the tool window that appears only when such
  threads exist. Creating one never depends on that section: a toolbar
  action is always there, and the composer's split button now offers
  both widenings ("Comment on file instead" / "Comment on project
  instead"), carrying a draft's selection along as provenance. Since
  there is no file to resolve by, `comment_add` takes `project` whenever
  several are open, and answers the usual `open_projects` error when it
  can't tell; `line` without `file` is a teaching 400. The served guide
  states the anchor ladder once: selection → line → file → project.
- File-level threads (#12): omit `line` on `comment_add` and the thread
  is about the file itself — its shape, its name, the README it lacks —
  with no anchor to drift and nothing to re-find. A page glyph in the
  gutter beside line 1 marks a file that has them; clicking it unfolds
  the conversation above the first line, above all the code it is about.
  The glyph is display only: it never anchors anything, and these threads
  orphan only when the file itself disappears, reopening by themselves
  when the path comes back. They carry `severity`, `order`, and
  `walkthrough` like any thread (a file-level step opens the file at the
  top), and the tool window lists them under the file node above its line
  threads. On the wire the absence is the shape: responses and listings
  for a file-level thread carry no `line` or `line_adjusted` at all.
  `navigate` without `line` now opens a file at the top; `anchor_text`
  without `line`, and `comment_reanchor` on a file-level thread, are
  teaching 400s.
- "Comment on File" in the editor context menu (#15): the entry point
  that needs nothing to exist first, so a file with no threads at all can
  still be commented on as a whole. The tool window's file node offers
  the same action.
- The composer for a thread being started is now a split button: submit
  as begun, or take the dropdown's "Comment on file instead" to land the
  same words as a file-level thread. A draft that began from a selection
  keeps the selected words as provenance — what sparked the comment,
  recorded without pretending to anchor it.
- In-repo agent skill (`skills/marginalis/`), installable globally for
  70+ agents via `npx skills add MuhammadFarag/marginalis -g`: it
  teaches an agent to find the server, fetch the served agent guide,
  and follow it. No wrapper script — plain HTTP.

### Changed

- Malformed `comment_add` payloads now get teaching 400s throughout
  (#13): every rejection names the field, says what is wrong with it,
  and says what to do instead — the manner the severity vocabulary set,
  applied to types, empty bodies and misplaced anchors alike.
- `comment_list` returns threads in the tool window's reading order — by
  file (directory-tree), file-level threads first within each file, then
  down the lines — instead of creation order.
- A `segment` may now ride a file-level thread: provenance, not anchor.
  The guide's Spans and File-level sections both teach it — the quoted
  words are what sparked the thread; address them specifically even when
  the thread is about the whole file.
- Agent guide: message-body formatting is now its own "Message bodies"
  section (was a footnote under the API reference) — names everything
  that renders (emphasis, inline code, links, lists, headings, tagged
  fences) and what deliberately doesn't (tables, images, raw HTML), and
  tells agents to use markdown where structure helps.
- Agent guide: the API reference now documents responses, not just
  inputs — every endpoint's return shape in the table, a full
  `comment_list` example (`thread_id`, structured `author {kind, name,
  id}`, `seen_by`/`newly_seen`, optional thread fields), so agents
  script against real shapes instead of guessing (#9).
- Agent guide: the unread-sweep habit now passes `project=` — a bare
  sweep spans every project open in the IDE and consumes read receipts
  across all of them (#9).
- Skill: slimmed to a pure bootstrap — find the server, fetch the
  served guide before the first margin call, follow it as the sole
  authority. The duplicated habit summaries are gone, so the skill no
  longer needs to change when the contract does.

## [0.1.24] - 2026-07-25

### Added

- `GET /api/marginalis/agent_guide`: the plugin serves its own agent
  manual — the full contract (turn etiquette, identity and read
  receipts, anchoring rules, severity and walkthrough vocabulary, orphan
  rescue, API reference) as markdown, version-matched by construction
  because it ships inside the plugin. Teaching any agent Marginalis is
  now one instruction: ping, then fetch the guide. CI verifies the guide
  mentions every endpoint.

### Changed

- `ping`'s `version` now comes from a build-stamped resource instead of
  platform plugin-manager lookups (which are internal API).
- README's agent-integration section leads with the served guide.

## [0.1.23] - 2026-07-25

### Changed

- Markdown rendering now uses the IDE's bundled Markdown plugin instead of
  shipping a private copy of the parser library. New plugin dependency:
  `org.intellij.plugins.markdown` (bundled and enabled by default in all
  JetBrains IDEs).
- Marketplace listing description rewritten around what makes Marginalis
  itself: a turn-based margin conversation protocol.

### Fixed

- All Marketplace verifier findings: internal API usage
  (`PluginManagerCore.getPlugin`), scheduled-for-removal API
  (`SimpleListCellRenderer.create`), and deprecated API usages replaced
  with their public, current equivalents.

## [0.1.22] - 2026-07-25

### Added

- Collapsing reply composer: idle panels fold the reply box to a single
  prompt row; it expands on click or restored draft and folds after
  submitting. Panels open in reading mode — Esc and the walk shortcuts
  work without a click.
- Walk shortcuts inside the thread panel: the platform's next/previous
  occurrence shortcuts drive Previous/Next Step with focus anywhere in
  the panel.
- Resolve auto-advances through every walk — ordinary threads too, not
  just guided walkthroughs.
- Multi-line selections keep their quote: the span clamps to the
  selection's first line instead of degrading to a whole-line thread.

### Fixed

- Reopening a thread panel after an external file reload: stale inlay
  bookkeeping made navigation move the caret without opening the panel
  and swallowed the first gutter click.

## [0.1.21] - 2026-07-24

### Changed

- Severity vocabulary is strict: `blocker` and `nit` only — legacy
  `high`/`medium`/`low` now get a teaching rejection instead of silent
  aliasing.
- Domain rules moved into the pure core module: walk ordering and stable
  totals, directory-tree ordering, severity parsing, orphan rescue as a
  guarded transition, aggregate-state precedence, and the anchoring
  decision ladder — one tested home each, shared by every surface.

## [0.1.20] - 2026-07-24

### Fixed

- Submit shortcut is a registered shortcut (⌘⏎/Ctrl-Enter no longer
  collides with editor actions on some keymaps); a keyboard shortcut
  moved off the refactoring row.

## [0.1.19] - 2026-07-24

### Added

- Resolve folds the thread panel: only open threads hold editor real
  estate.

### Changed

- README and Marketplace description caught up with the product.
