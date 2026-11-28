# See every thread of a file from the editor's tab row

- **Key:** MARG-283 (schrek1/marginalis#283)
- **Scenario:** `FileThreadsInTabRowTest`

## Protects

- The editor's tab row shows the Marginalis button only for a file with threads; its tooltip counts them.
- A click opens a popup under the button listing every thread of the file: both walkthroughs, loose comments and
  resolved steps; file-level first, then by line, resolved ones greyed out at the end.
- Choosing a row opens that thread at its line.

## Automated

`./gradlew uiSandboxTest --tests '*FileThreadsInTabRowTest'`. On `review_target.py` with a resolved step, a loose
comment and steps of two walkthroughs:

- `greeting.py` (no threads) shows no button; `review_target.py` shows it with "4 margin threads in this file"
- the popup lists the four threads by line, the resolved step last and greyed, rows like `L5  Comment …` and
  `L6  review #2 …`, under the button
- choosing the tour step opens it in the editor with the caret on its line, and the popup closes

## Manual

1. Type in the open popup → the rows filter.
2. Right-click in the editor → *N margin threads in this file* opens the same popup; so does Find Action.

## On main

Without MARG-283 the tab row has no Marginalis button, and every case but the first fails.
