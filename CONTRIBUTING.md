# Contributing to Marginalis

Thank you for considering a contribution. This page says how a change
gets from your branch into a release, and what to expect from us along
the way.

## Before you start

- Open work lives in [GitHub issues](https://github.com/MuhammadFarag/marginalis/issues).
  Comment on the issue you want to pick up, or open one for a new idea.
- An issue labelled `refine` needs a design conversation first. Please
  have it on the issue before writing code.
- Keep a change to one concern. Small pull requests merge sooner.

## Building and testing

JDK 21 or newer, no other setup:

```sh
./gradlew buildPlugin    # zip in build/distributions/
./gradlew runIde         # a separate IDE instance with the plugin
./gradlew :core:test     # domain tests
./gradlew test           # platform tests against a real in-memory IDE
```

CI is the real check. It compiles against the platform floor and runs
the Plugin Verifier against that floor and the newest released IntelliJ
IDEA. A local build can pass where CI fails, so watch the checks on your
pull request.

## Opening a pull request

- Open it against `main` in this repository. A stack of small pull
  requests is welcome.
- Every commit builds and passes the tests. We merge by rebase, so your
  commits land on `main` as you wrote them.
- Keep "Allow edits from maintainers" on. We may rebase your branch
  before merging, and we will say so when we do.
- For a change you can see in the IDE, attach a screenshot or a short
  recording.
- A changelog entry under `[Unreleased]` is welcome but optional.
  `CHANGELOG.md` becomes the Marketplace "What's New", so we usually
  write or rework the entry at release.

## What every change must respect

A pull request that follows these rules is the one most likely to merge
as written.

- **Tests.** A behaviour change comes with a test that fails without it.
- **Platform floor.** The oldest supported IDE is the `sinceBuild`
  declared in `build.gradle.kts`. Use platform API that exists there,
  and prefer long-stable public API.
- **No reflection, no internal API.** The build rejects reflection, and
  the Plugin Verifier rejects internal and scheduled-for-removal API.
- **Experimental platform API** is allowed only when no public
  alternative exists. It then sits behind a setting that is off by
  default, is used by one class only, behind an interface of ours, and
  has a full fallback.
- **Architecture.** `core/` is pure Kotlin and imports nothing from the
  plugin module. The plugin module is adapters around it.
- **Agent contract.** A change to the HTTP API or to agent-facing
  behaviour updates the served guide,
  `src/main/resources/marginalis/agent-guide.md`. Leave
  `skills/marginalis/SKILL.md` alone; it is only a bootstrap.
- **Comments.** Write code that explains itself. Comment only what the
  code cannot say, typically a platform quirk.

[AGENTS.md](AGENTS.md) holds the full conventions, including naming,
icons and line numbering. It is written for coding agents and reads
well for people too.

## How we handle pull requests

Marginalis is a side project. We read every pull request, but we cannot
always give it the review it deserves. When adapting a change is quicker
than a review round, we do that: we merge it and follow up, or we
rebuild it on our side. It is not a judgement on your work.

What you can count on:

- Your commits keep your name, whether we merge them as written or
  adapt them.
- When we rebuild a change ourselves, you stay credited: as co-author
  on our commits, and by name in the release notes.
- Your pull request ends merged or closed, with a link to what landed.
- If we do not take a change, we say why.

When time allows, we also review, explain what our follow-up changed,
and talk a design through before we rebuild it. We ask for changes
mainly when CI is red or one of the rules above is broken.

## Using AI tools

Use whatever tools you like, coding agents included. This project is
built that way.

- **It is yours.** However it was written, the contribution is yours.
  You stand behind it and see it through. That includes its quality:
  hold what your tools produce to the standard of the code around it
  before you send it.
- **No agent attribution.** Leave out `Co-Authored-By` trailers for
  agents and "generated with" lines, in commits and in pull request
  text.
- **Show it works.** Run the change in a real IDE before you open the
  pull request, and attach a screenshot or a short recording (a GIF is
  fine) of it running.
- **Same rules.** The rules above apply to every change. Point your
  agent at [AGENTS.md](AGENTS.md) and it will know them. Most coding
  agents read it without being told.

## Sloppy pull requests may be closed

Whoever or whatever wrote them. That means a change that was never run,
code below the standard of the code around it, a description that does
not match the diff, unrelated churn, rules above ignored, or questions
left unanswered.

## License

Marginalis is licensed under the [Apache License 2.0](LICENSE). By
contributing, you agree that your contribution is licensed under the
same terms.
