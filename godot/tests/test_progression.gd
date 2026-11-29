extends TestCase
## Levels and the Moonblade's arts: the skill, heavy art and burst are hers
## from the first fight; XP raises levels, which open the dash and the blade
## orbit and make her stronger.


func test_levels_and_unlocks() -> void:
	var p := Progression.new()
	check_eq(p.level, 1, "she starts at level 1")
	check(p.unlocked("crescent") and p.unlocked("comet") and p.unlocked("starfall"), "skill, heavy art and burst from the start")
	check(not p.unlocked("phase") and not p.unlocked("orbit"), "the dash and the orbit wait")
	var ups: Array = []
	p.leveled.connect(func(lv, art): ups.append([lv, art]))
	p.gain(Progression.need(1))
	check_eq(p.level, 2, "enough XP: level 2")
	check(p.unlocked("phase") and not p.unlocked("orbit"), "level 2 opens Phase Step only")
	check_eq(ups.back(), [2, "phase"], "the level-up names the new art")
	p.gain(Progression.need(2) + Progression.need(3) + Progression.need(4))
	check_eq(p.level, 5, "XP carries over several levels")
	check(p.unlocked("orbit"), "by level 5 every art is open")
	check(p.damage_bonus() > 1.2, "the blade hits harder")
	check(Progression.max_health_at(5) > Progression.max_health_at(1), "more health")
	var q := Progression.new()
	q.from_dict(p.to_dict())
	check_eq(q.level, 5, "level survives a save")


func test_arts_ready_in_game() -> void:
	var tree := Engine.get_main_loop() as SceneTree
	var main: Node = load("res://scenes/main3d.tscn").instantiate()
	tree.root.add_child(main)
	await tree.process_frame
	await tree.process_frame
	check_eq(main.play.held_id(), "moonblade", "she starts with her Moonblade")
	main.play.use_skill()
	check(main.play.skill_cooldown > 0.0, "Arcane Comet flies at level 1")
	main.play.energy = 0.0
	main.play.use_burst()
	check_eq(main.play.energy, 0.0, "Violet Starfall waits for its charge")
	main.play.energy = Play3D.BURST_COST
	main.player._action = 0.0   # the comet's cast is over
	main.play.use_burst()
	check(main.play.energy < Play3D.BURST_COST, "charged, the burst goes off at level 1")
	main.play.prog.gain(Progression.need(1) + Progression.need(2) + Progression.need(3) + Progression.need(4))
	check_eq(main.player.max_health, Progression.max_health_at(5), "levelling raises max HP")
	main.queue_free()
	await tree.process_frame
