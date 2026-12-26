# Contributing

[← README](README.md)

## Pull request rules

1. **Always target the `dev_0.x` branch.** Branch off from it and open the pull request against it. Pull requests to `main` are not accepted.
2. **One pull request holds one feature.** As with the single responsibility principle in object-oriented design, a pull request should have one reason to change. If you cannot describe it in one sentence without "and", split it. A bug fix or a refactoring counts as one, too.
3. **Do not touch files that have nothing to do with that feature.** Send typos, formatting and renames you come across separately. Strings, documents and compatibility lists the feature needs belong in the same pull request.
4. **Write in English.** This covers titles, descriptions, commit messages and documents, except `README.ko.md`, the Korean copy of the README: change both together. Text shown in the app needs both Korean and English; [Architecture](docs/architecture.md#languages) explains where it goes.

If another pull request has to go in first, put its number at the top of the description.

## Pull request titles

Use the [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) form `type(scope): change`. The scope is a short name for the feature or screen you changed.

| Type | Use it for |
|---|---|
| `feat` | A new feature |
| `fix` | A bug fix |
| `ui` | Look, layout or wording only, with the same behavior |
| `perf` | Better speed, memory or battery use |
| `refactor` | Tidying code without changing what it does |
| `docs` | Documents only |
| `compat` | Newly checked versions in `devices.json` or `apps.json` |
| `chore` | Build, version and repository upkeep |

```text
feat(panel): add resizing for app widgets
fix(phone-link): show a text only once after reconnecting
ui(audio): wrap the codec buttons on narrow screens
```

If more than one type fits, it is time to split the pull request. If existing settings or behavior change in an incompatible way, add `!` as in `feat(grid)!:` and explain why in the description.

## Code

- A class does one thing. Put a new feature in a new class where you can, and add only the connecting code to existing ones.
- Use the classes and functions that already exist. [Architecture](docs/architecture.md) gives the overview.
- If you hook an app, update [`features.json` and `apps.json`](docs/compatibility.md#editing-the-lists) as well.
- Never change read-only system files.

## Before you send it

- The [build](docs/building.md) and lint have to pass.
- In the description, say what changed, which device and firmware you checked it on, and what you could not check.
- Remove phone numbers, accounts and serial numbers from logs and screenshots.

If you only want to tell us whether a feature works, send a [report](docs/compatibility.md#reporting) instead of a pull request.
