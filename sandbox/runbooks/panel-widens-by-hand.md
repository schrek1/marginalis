# A thread panel widens by dragging its right edge

- **Key:** MARG-317 (schrek1/marginalis#317)
- **Scenario:** `PanelWidensByHandTest`

## Protects

- A thread panel in the editor opens at its default width (the editor's visible width less 120 px, between 360 and
  800 px) and widens by dragging its right edge, past 800 px, up to the editor's visible width less 120 px. The
  editor never scrolls sideways. Its messages reflow to the new width.
- The thread keeps the dragged width while the IDE runs, also when its panel is closed and opened again. Other
  threads open at the default width. The Margin tab is unchanged.

## Automated

`./gradlew uiSandboxTest --tests '*PanelWidensByHandTest'`

- the panel opens at its default width, with a strip at least 16 px wide along its right edge to drag
- dragging the right edge widens the panel past its default width, the message reflows, no sideways scrolling
- the thread keeps its width when opened again
- the panel widens no further than the editor's visible width less the room on the right
- another thread opens at the default width

## Manual

1. Open `src/order_status.py`, have the agent post a long message on line 13 and open the thread → the panel has its
   usual width.
2. Hover the panel's right edge: along a strip about 17 px wide the cursor turns into a sideways arrow and a thin bar
   in the thread's colour shows. Drag it right → the panel widens and
   the message reflows; drag far right → it stops 120 px short of the editor's right edge.
3. Close the thread and open it again → it opens as wide as you left it. Restart the IDE → back to the default.

## On main

Not recorded yet.
