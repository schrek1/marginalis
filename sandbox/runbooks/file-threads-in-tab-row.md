# See every thread of a file from the editor's tab row

- **Key:** MARG-283 (schrek1/marginalis#283)
- **Scenario:** `FileThreadsInTabRowTest`

## Protects

- The editor's tab row shows the Marginalis button only for a file with threads; its tooltip counts them.
- A click opens a popup under the button listing every thread of the file: both walkthroughs, loose comments and
  resolved steps; file-level first, then by line, resolved ones greyed out at the end.
- Choosing a row opens that thread at its line.
- The button shows the thread count next to its icon, and Previous / Next arrows sit on either side of it in one rounded pill
  (tooltips "Previous / Next Marginalis thread"). They open the nearest open thread above / below the caret, by
  line; an arrow with nothing that way is disabled (no wrap), and the whole pill hides without threads.

## Automated

`./gradlew uiSandboxTest --tests '*FileThreadsInTabRowTest'`. On `review_target.py` with a resolved step, a loose
comment and steps of two walkthroughs:

- `greeting.py` (no threads) shows no button and no arrows; `review_target.py` shows the button with
  "4 margin threads in this file"
- the popup lists the four threads by line, the resolved step last and greyed, rows like `L5  Comment …` and
  `L6  review #2 …`, under the button
- choosing the tour step opens it in the editor with the caret on its line, and the popup closes
- the arrows sit on either side of the button in one pill [‹ | icon + count | ›], their tooltips name Marginalis
- from the tour step (the last open thread) Next is disabled; Previous opens review step 2, then the loose comment,
  where Previous is disabled (the resolved step above does not count); Next goes back to review step 2

## Manual

1. Type in the open popup → the rows filter.
2. Right-click in the editor → *N margin threads in this file* opens the same popup; so does Find Action.
3. Find Action → *Next Margin Thread in File* steps like the arrow; assign it a shortcut and press it.

## On main

Without MARG-283 the tab row has no Marginalis button or arrows, and every case but the first fails.
