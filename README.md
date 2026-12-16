[![CI](https://github.com/rodi0878/NNPTP26-2/actions/workflows/ci.yml/badge.svg)](https://github.com/rodi0878/NNPTP26-2/actions/workflows/ci.yml)

[![codecov](https://codecov.io/gh/rodi0878/NNPTP26-2/graph/badge.svg?token=7Y6B0HFZ1G)](https://codecov.io/gh/rodi0878/NNPTP26-2)

## Interactive command quoting

Use matching single or double quotes for arguments containing spaces, for example
`project add "Programming Course"`. An unclosed quote rejects the entire command
without changing data and displays an error asking you to close the quote. The
interactive session stays open so you can enter a corrected command.
Escaped quotes inside a quoted argument are treated as text, not closing quotes.
`project add` and `project edit` reject extra arguments, so an unquoted name such as
`project add My new project` prints usage instead of creating a project.

## Saving data

Data is stored in `.taskpulse` in the current working directory. Every command that
changes data is saved as soon as it succeeds, both for one-shot commands passed as
arguments and in the interactive session, so changes survive even if the session is
ended without `exit`. The success message is printed only after the data is saved.
If saving fails, an `Error: Changes could not be saved and were reverted: ...`
message is shown instead and the change is undone in the running session. Read-only
commands such as `project list` do not write any files.

## CLI option values

For `task list`, `task add` and `worklog log`, use `--option=value` when a value
begins with `--`, for example `task list --search=--overdue`,
`task add <project-id> "Title" --desc="--verbose details"` or
`worklog log <task-id> 30 --author Dev --desc="--verbose details"`.
The space-separated form still rejects another switch as a missing value.
Unknown options and value options without a following value are rejected.

The estimate overrun filter accepts both `task list --exceeded 10` and
`task list --exceeded=10`. Both show tasks whose recorded time exceeds their
estimate by more than 10 minutes. `--exceeded` and `--exceeded=` use a zero-minute
threshold. Negative or invalid thresholds are rejected.

## Project details

```text
project show <project-id>
```

Besides the project name and description, the output summarizes the project's tasks:
the number of tasks in each state, how many of them are overdue and the total
recorded minutes, for example:

```text
Tasks:       2 (TODO 1, IN_PROGRESS 1, BLOCKED 0, DONE 0)
Overdue:     1
Recorded:    45 min
```

## Worklog list filter

```text
worklog list <task-id> [--author <author>]
```

With `--author`, only worklogs recorded by that author are listed and the
`Total` line sums only those records. The author name is matched ignoring case
and surrounding spaces; a blank author is rejected.

## Task creation options

```text
task add <project-id> <title> [description] [--priority <priority>] [--estimate <minutes>] [--due <YYYY-MM-DD>]
```

Defaults are `MEDIUM` priority, no estimate or due date.
An invalid or unknown option is rejected and task is not created.

## Task list output

`task list` prints each task as `ID | State | Priority | Due date | Title`.
The due date is displayed as `YYYY-MM-DD`, or `-` when no due date is set:

```text
<task-id> | TODO | HIGH | 2026-12-20 | Finish project
<task-id> | TODO | MEDIUM | - | Read documentation
```

Dates are also shown when filtering or sorting, for example with
`task list --sort duedate` or `task list --from 2026-12-01 --to 2026-12-31`.
With `--exceeded`, the estimate overrun is appended after the title as before.

## Moving tasks between projects

```text
task move <task-id> <project-id>
```

Moves a task to another existing project. The task keeps its identifier, state,
labels, estimate, due date and worklogs. An unknown target project or the task's
current project is rejected and the task is left unchanged.

## Report export

```text
report export <project-id> --format <markdown|json> [--output <file-path> [--overwrite]]
```

Without `--output`, the report is printed to the console. With `--output`, an
existing file is never replaced by default and the command fails with an error.
Add `--overwrite` to explicitly allow replacing an existing report file;
`--overwrite` is rejected when no `--output` is given.

## Workspace backup and restore (FEATURE-005)

Use the following commands either interactively or as application arguments:

```text
workspace export "backup.zip"
workspace import "backup.zip"
workspace import "external-csv-directory"
```

Export writes a compressed ZIP snapshot of the current workspace.
The destination must not already exist; its parent directory must exist.
Import **replaces the entire current workspace**, rather than merging records.
Back up your current workspace first. Imported data is saved to `.taskpulse`
as soon as the import succeeds, like other commands.

A bundle must contain `projects.csv`, `tasks.csv`, and `worklogs.csv` at its root,
using the same UTF-8 headers and column order as TaskPulse's CSV storage. Include
header-only files for empty entity collections. Import accepts either a directory
containing those files or a ZIP containing exactly those three entries. ZIP paths,
duplicate entries, missing files, incorrect headers, invalid values and broken
project/task references are rejected before the current session is changed.
Each imported CSV file is limited to 64 MiB of uncompressed data. Other files in a
CSV directory are ignored. Paths containing spaces should be quoted interactively.

## Recorded time limit

The total recorded time of one task can be at most 9223372036854775807 minutes.
A worklog that would push a task past this limit is rejected and the task is left
unchanged. Workspace files containing such worklogs fail to load with an error.
A report export fails with an error when the recorded time of the whole project
exceeds the same limit.

## CSV quoting

Fields containing commas, double quotes or line breaks must be enclosed in double
quotes. A literal double quote inside a quoted field is written as `""`.
Opening quotes must be at the start of a field; after a closing quote, only a
comma, line ending or end of file is allowed. Spaces outside quoted fields are
not ignored. Malformed quoting causes loading or import to fail with an error
instead of silently changing field values.

# See also

* [BACKLOG](BACKLOG.md)
* [CONTRIBUTING](CONTRIBUTING.md)
* [PRD](PRD.md)
