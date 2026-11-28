# A narrow tool window keeps its title and every header button

- **Key:** MARG-246 (schrek1/marginalis#246)
- **Scenario:** `ToolWindowHeaderInANarrowWindowTest`

## Protects

- In a 320 px Marginalis tool window the header shows the window's title and every button left in it: the four step
  arrows, Filter, Submit round, then the platform's ⋮ and —.
- The rarely used actions live in the window's ⋮ menu: Comment on Project, Walkthrough Layout, Expand, Collapse, Make
  every open thread live, Stop agents, Resolve All, Delete All.

## Automated

`./gradlew uiSandboxTest --tests '*ToolWindowHeaderInANarrowWindowTest'`

- the tool window is narrow (setup)
- the title and every header button fit in the header
- the step arrows stay in the header
- the rarely used actions moved into the ⋮ menu

## Manual

1. Narrow the Marginalis tool window to about 320 px and hover its header → "Marginalis" stays readable and no button is
   cut off at the left.
2. Open ⋮ → the moved actions are at the top, and each works as it did in the header.

## On main

All 16 actions sit in the header: they need about 460 px, so at 320 px the platform drops the title and clips the
leftmost buttons. "the title and every header button fit in the header" and "the rarely used actions moved into the ⋮
menu" fail.
