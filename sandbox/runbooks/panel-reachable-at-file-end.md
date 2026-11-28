# A thread near the end of a short file can be read to its end

- **Key:** MARG-286 (schrek1/marginalis#286)
- **Scenario:** `PanelReachableAtFileEndTest`

## Protects

- A thread panel anchored a few lines above the end of a short file, taller than what is left of the file below
  it, can be scrolled fully into view: the last reply and the reply box are never stuck below the editor's edge.

## Automated

`./gradlew uiSandboxTest --tests '*PanelReachableAtFileEndTest'`

- scrolled down as far as it goes, the panel's bottom with the reply box is in view

## Manual

1. Open `src/order_status.py` (30 lines). Have the agent post a thread on line 27 and a long reply, open the
   thread, and scroll down as far as the editor goes → the whole panel shows, the reply box at its bottom.

## On main

Not recorded yet.
