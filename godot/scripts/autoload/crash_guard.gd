class_name CrashGuard
extends RefCounted
## Breadcrumbs for crashes we cannot see. Before each step of opening the
## world (loading files, building each system, the warm-up) the step's name
## is written to user://session.txt. A clean arrival in play (or the menu)
## overwrites it. If the game was killed mid-load, the next launch finds the
## last step it reached, shows it on the title screen, and the next attempt
## opens the world on safe settings (Low preset, no warm-up). Only loading
## steps count: an app closed during play or swiped away is not a crash.

const PATH := "user://session.txt"
const LOADING := ["loading:", "world:", "warm:"]

## The step the last session died in ("" when it ended well).
static var last_crash := ""
## Set when the last attempt to open the world crashed: open it safely.
static var safe_next := false


## Read what the previous session left. Call once at startup.
static func check() -> void:
	if not FileAccess.file_exists(PATH):
		return
	var f := FileAccess.open(PATH, FileAccess.READ)
	if f == null:
		return
	var stage := f.get_as_text().strip_edges()
	for p in LOADING:
		if stage.begins_with(p):
			last_crash = stage
			safe_next = true
			return


## Record the step about to run (flushed to disk at once).
static func mark(stage: String) -> void:
	var f := FileAccess.open(PATH, FileAccess.WRITE)
	if f:
		f.store_string(stage)
		f.close()


## The world opened and play began (or the menu showed): no crash pending.
static func ok(where: String) -> void:
	mark(where)
	safe_next = false
