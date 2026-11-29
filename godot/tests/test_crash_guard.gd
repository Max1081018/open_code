extends TestCase
## A crash mid-load is noticed on the next launch (and only mid-load).


func test_loading_crash_is_detected_and_play_is_not() -> void:
	var keep := FileAccess.get_file_as_string(CrashGuard.PATH) if FileAccess.file_exists(CrashGuard.PATH) else ""
	CrashGuard.mark("world:built town")
	CrashGuard.last_crash = ""
	CrashGuard.safe_next = false
	CrashGuard.check()
	check_eq(CrashGuard.last_crash, "world:built town", "a session that died while building the world is reported")
	check(CrashGuard.safe_next, "and the next attempt uses safe settings")
	CrashGuard.ok("play")
	CrashGuard.last_crash = ""
	CrashGuard.check()
	check_eq(CrashGuard.last_crash, "", "a session that reached play is not a crash")
	check(not CrashGuard.safe_next, "and keeps the player's settings")
	CrashGuard.mark("menu")
	CrashGuard.check()
	check_eq(CrashGuard.last_crash, "", "closing the app on the menu is not a crash either")
	if keep != "":
		CrashGuard.mark(keep)
