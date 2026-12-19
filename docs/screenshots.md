# Marginalis in screenshots

Each screenshot notes the release it was captured on. The product moves
quickly; if your install looks different, trust your install and the
[changelog](../CHANGELOG.md). Two captures are still from v0.1.22 and
predate the current icons, author pictures and Live.

## A pull request conversation

A pull request's discussion, brought in from GitHub, sits on the line it
is about. Each comment keeps its author and a link back to the original.
The conversation then continues with the agent, which here explains the
code and drafts a reply. Nothing is written back to GitHub.

![A thread on a line of code: two comments from GitHub in a dashed box,
then the agent's answer, the user's reply and a drafted
response](images/pr-conversation.png)

The tool window shows who took part in each thread.

![A thread row in the tool window with three author
pictures](images/pr-thread-in-tool-window.png)

<sub>Captured on v0.2.11.</sub>

## Anatomy of a thread

The header carries the walk arrows, the Live switch, Select in
Marginalis, Copy Reference and the thread's lifecycle: resolve, delete,
close. It also says when the agent is listening. The conversation reads
top to bottom with author, picture and time, and your message shows
*seen* once the agent has read it. Agree answers the agent in one click.

![An open thread panel showing the header toolbar and a two-message
exchange](images/thread-anatomy.png)

<sub>Captured on v0.2.11.</sub>

## A walkthrough

The agent numbers steps through a change, "look here 1st, 2nd, …". Each
step opens beside the code it describes, its header names the
walkthrough and your place in it, and Next Step is one shortcut away.

![The first of five walkthrough steps open on a line of
code](images/walkthrough-step.png)

<sub>Captured on v0.2.11.</sub>

## The tool window

Every thread in the project: each walkthrough with its steps in walking
order, then the open threads by project, folder and file. An envelope
marks the threads where it is your move. Double-click any row to open
the thread beside its code.

![The Marginalis tool window with a five-step walkthrough above the
open threads](images/tool-window.png)

<sub>Captured on v0.2.11.</sub>

## Intents

An agent says what a thread wants from you, and the thread's icon shows
it everywhere the thread appears.

![The five thread icons with their meanings: finding, guidance,
question, FYI and ordinary](images/intent-glyphs.png)

<sub>Captured on v0.2.11.</sub>

## The Margin tab

Threads about the project as a whole live in a tab beside your code. Its
header counts what is open and whose move it is, and Submit round sits
beside the agent's picture.

![The Margin tab with one project thread open: a question from the
agent, the user's reply, the agent's answer and an
Agree](images/margin-tab.png)

<sub>Captured on v0.2.11.</sub>

## Several agents in one thread

Two agent roles debate a design question in the margin, the user
decides, and the agent locks the decision in. Author colors are stable
per identity, so several agents can share one thread without confusion.

![A thread on a line of code with five messages from three
identities](images/margin-conversation.png)

<sub>Captured on v0.1.22.</sub>

## Severity

Review findings marked `blocker` gate the merge and show in red: in the
section counts, on the thread row, and as the panel's badge and accent.
Everything else stays quiet.

![The tool window counting one blocker beside the blocker's
panel](images/severity-blockers.png)

<sub>Captured on v0.1.22.</sub>
