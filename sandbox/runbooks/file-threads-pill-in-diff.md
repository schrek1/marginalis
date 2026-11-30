# The tab row's thread pill on a diff tab

- **Key:** MARG-301 (schrek1/marginalis#301)
- **Scenario:** `FileThreadsPillInDiffTest`

## Protects

- A diff tab (a commit, Repository Diff or pull request diff) shows the tab row's pill `‹ icon N ›` for the file the
  diff currently shows, counting that file's threads.
- Previous / Next and choosing a row of the list open the thread inside the diff, at the line the diff shows it on,
  in side-by-side and Unified view; no file tab opens. A thread the diff's text does not hold is not stepped to, but
  stays in the list.
- Moving to another file of a multi-file diff updates the pill to that file.

## Automated

`./gradlew uiSandboxTest --tests '*FileThreadsPillInDiffTest'`. Threads on `review_target.py` lines 2, 6 and 9
(`legacy_helper`, which the review's copy removes) and on `greeting.py` line 6; the review diff of
`ReviewDiffWalkthroughTest` (its copies move `review_target.py` down by three lines):

- the review diff's pill reads "3 margin threads in this file"
- from the top, Next opens the line-2 thread at diff line 4, then the line-6 thread at diff line 8, where Next is
  disabled; Previous goes back to diff line 4; the diff stays in front each time
- the list holds all three threads; choosing the line-6 one opens it in the diff at diff line 8
- the review's next file, `greeting.py`, turns the pill to "1 margin thread in this file"
- a Local Changes diff side by side counts 3, and Next opens the line-2 thread in the diff on file line 2
- a revision diff in Unified view counts 3, and Next opens the line-2 thread in the unified editor on its line

## Manual

1. Commit tool window → a changed file with threads → Show Diff: the pill counts its threads; ‹ › and the list stay
   in the diff tab.
2. Repository Diff over several files: Next File (the diff's own arrow) → the pill follows the file.

## On main

Without MARG-301 a diff tab's pill reads the diff's own file, which is no project file: the pill is hidden and every
case after `build` fails.
