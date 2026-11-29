class_name SlimeBody
extends Node3D
## The common foes of the islands as elemental slimes (the everyday monster
## of anime action RPGs): a glossy jelly body with a glowing core, big glossy
## eyes, a little crown of its element (leaves, a flame, ice, a droplet, a
## crystal, a wind ring, a stone), and lively procedural motion: a breathing
## bob, hops when it moves, a squash-and-pounce attack, a puff before it
## spits, a squish when struck, a melt when it falls.
##
## It answers the same clip names the humanoid foes play (the enemy's spec),
## mapped by meaning: "...Idle" bobs, "Walk"/"Jog" hop, "Sword.../Punch..."
## pounce, "Spell.../Throw" puff, "Hit..." squish, "Death..." melt.

const ELEMENTS := {
	"dendro": [Color(0.42, 0.85, 0.32), Color(0.85, 1.0, 0.55)],
	"hydro": [Color(0.28, 0.58, 1.0), Color(0.7, 0.9, 1.0)],
	"cryo": [Color(0.62, 0.86, 1.0), Color(0.95, 1.0, 1.0)],
	"pyro": [Color(1.0, 0.48, 0.22), Color(1.0, 0.86, 0.4)],
	"electro": [Color(0.66, 0.4, 1.0), Color(0.92, 0.78, 1.0)],
	"anemo": [Color(0.42, 0.95, 0.78), Color(0.88, 1.0, 0.95)],
	"geo": [Color(1.0, 0.74, 0.32), Color(1.0, 0.93, 0.62)],
}
## Foe kind -> element (kinds not listed keep their humanoid model).
const KINDS := {
	"zombie": "electro", "shade": "electro", "void_shade": "electro", "void_caller": "electro",
	"thornling": "dendro", "vine_stalker": "dendro",
	"wisp_caller": "hydro", "tide_caller": "hydro",
	"rime_shade": "cryo", "crystal_husk": "cryo",
	"sand_thrower": "geo",
	"ember_caller": "pyro",
	"gale_sprite": "anemo",
}

var anim: AnimationPlayer
var body: Node3D


static func wants(kind: String) -> bool:
	return KINDS.has(kind)


## A slime for foe `kind`, with a clip for every name in `clips`.
static func build(kind: String, clips: Array) -> SlimeBody:
	var s := SlimeBody.new()
	s.name = kind
	var el: String = KINDS.get(kind, "dendro")
	var cols: Array = ELEMENTS[el]
	s.set_meta("style", {"height": 1.15, "speed": 1.0})
	s.set_meta("element", el)
	s.body = Node3D.new()
	s.body.name = "Body"
	s.add_child(s.body)
	# The jelly.
	var jelly := MeshInstance3D.new()
	var sm := SphereMesh.new()
	sm.radius = 0.52
	sm.height = 0.9
	sm.radial_segments = 28
	sm.rings = 16
	jelly.mesh = sm
	jelly.position = Vector3(0, 0.45, 0)
	var mat := ShaderMaterial.new()
	mat.shader = load("res://scripts/shaders/slime.gdshader")
	mat.set_shader_parameter("body_color", cols[0])
	mat.set_shader_parameter("core_color", cols[1])
	jelly.material_override = mat
	s.body.add_child(jelly)
	# Big glossy eyes with a catchlight, and a little blush.
	var eye_mat := StandardMaterial3D.new()
	eye_mat.albedo_color = Color(0.06, 0.05, 0.1)
	eye_mat.roughness = 0.1
	eye_mat.metallic_specular = 1.0
	var shine := StandardMaterial3D.new()
	shine.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	shine.albedo_color = Color(1, 1, 1)
	var blush := StandardMaterial3D.new()
	blush.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	blush.albedo_color = Color(1.0, 0.55, 0.65, 0.55)
	blush.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	for side in [-1.0, 1.0]:
		var eye := MeshInstance3D.new()
		var em := SphereMesh.new()
		em.radius = 0.085
		em.height = 0.15
		eye.mesh = em
		eye.material_override = eye_mat
		eye.position = Vector3(side * 0.16, 0.55, 0.43)
		s.body.add_child(eye)
		var glint := MeshInstance3D.new()
		var gm := SphereMesh.new()
		gm.radius = 0.025
		gm.height = 0.05
		glint.mesh = gm
		glint.material_override = shine
		glint.position = eye.position + Vector3(side * -0.025 + 0.02, 0.04, 0.07)
		s.body.add_child(glint)
		var cheek := MeshInstance3D.new()
		var cm := SphereMesh.new()
		cm.radius = 0.05
		cm.height = 0.03
		cheek.mesh = cm
		cheek.material_override = blush
		cheek.position = Vector3(side * 0.26, 0.44, 0.42)
		cheek.rotation.x = PI * 0.5
		s.body.add_child(cheek)
	s._crown(el, cols)
	# Motion.
	s.anim = AnimationPlayer.new()
	s.anim.name = "AnimationPlayer"
	s.add_child(s.anim)
	var lib := AnimationLibrary.new()
	var made := {}
	for c in clips:
		var clip := String(c)
		if clip == "" or made.has(clip):
			continue
		made[clip] = true
		lib.add_animation(clip, _motion(clip))
	s.anim.add_animation_library("", lib)
	return s


## The element's little crown, riding on top of the jelly.
func _crown(el: String, cols: Array) -> void:
	var top := Node3D.new()
	top.position = Vector3(0, 0.9, 0)
	body.add_child(top)
	var glow := StandardMaterial3D.new()
	glow.albedo_color = cols[1]
	glow.emission_enabled = true
	glow.emission = cols[0]
	glow.emission_energy_multiplier = 0.8
	var solid := StandardMaterial3D.new()
	solid.albedo_color = (cols[0] as Color).darkened(0.25)
	solid.roughness = 0.6
	match el:
		"dendro":
			for side in [-1.0, 1.0]:
				var leaf := MeshInstance3D.new()
				var lm := SphereMesh.new()
				lm.radius = 0.13
				lm.height = 0.06
				leaf.mesh = lm
				leaf.material_override = solid
				leaf.position = Vector3(side * 0.09, 0.05, 0)
				leaf.rotation = Vector3(0, 0, side * -0.6)
				leaf.scale = Vector3(1.0, 1.0, 0.55)
				top.add_child(leaf)
		"pyro":
			var flame := MeshInstance3D.new()
			var fm := CylinderMesh.new()
			fm.top_radius = 0.0
			fm.bottom_radius = 0.11
			fm.height = 0.3
			flame.mesh = fm
			flame.material_override = glow
			flame.position = Vector3(0, 0.12, 0)
			top.add_child(flame)
		"cryo":
			for k in 3:
				var shard := MeshInstance3D.new()
				var pm := PrismMesh.new()
				pm.size = Vector3(0.08, 0.24 - k * 0.04, 0.08)
				shard.mesh = pm
				shard.material_override = glow
				var a := (k - 1) * 0.5
				shard.position = Vector3(sin(a) * 0.1, 0.08, 0)
				shard.rotation.z = -a * 0.8
				top.add_child(shard)
		"hydro":
			var drop := MeshInstance3D.new()
			var dm := SphereMesh.new()
			dm.radius = 0.08
			dm.height = 0.16
			drop.mesh = dm
			drop.material_override = glow
			drop.position = Vector3(0, 0.1, 0)
			top.add_child(drop)
		"electro":
			var gem := MeshInstance3D.new()
			var gm := PrismMesh.new()
			gm.size = Vector3(0.12, 0.26, 0.12)
			gem.mesh = gm
			gem.material_override = glow
			gem.position = Vector3(0, 0.1, 0)
			top.add_child(gem)
		"anemo":
			var ring := MeshInstance3D.new()
			var rm := TorusMesh.new()
			rm.inner_radius = 0.2
			rm.outer_radius = 0.24
			ring.mesh = rm
			ring.material_override = glow
			ring.position = Vector3(0, -0.05, 0)
			ring.rotation.x = 0.25
			top.add_child(ring)
		"geo":
			var stone := MeshInstance3D.new()
			var bm := BoxMesh.new()
			bm.size = Vector3(0.18, 0.14, 0.16)
			stone.mesh = bm
			stone.material_override = solid
			stone.position = Vector3(0, 0.06, 0)
			stone.rotation = Vector3(0.3, 0.6, 0.2)
			top.add_child(stone)


## Squash-and-stretch motion for a clip name.
static func _motion(clip: String) -> Animation:
	var n := clip.to_lower()
	var a := Animation.new()
	var sc := a.add_track(Animation.TYPE_VALUE)
	a.track_set_path(sc, NodePath("Body:scale"))
	var ps := a.add_track(Animation.TYPE_VALUE)
	a.track_set_path(ps, NodePath("Body:position"))
	for t in [sc, ps]:
		a.track_set_interpolation_type(t, Animation.INTERPOLATION_CUBIC)
	var keys: Array   # [time, scale, position]
	if n.contains("death"):
		a.length = 0.8
		keys = [[0.0, Vector3(1, 1, 1), Vector3.ZERO], [0.15, Vector3(1.2, 0.8, 1.2), Vector3.ZERO],
			[0.8, Vector3(1.7, 0.12, 1.7), Vector3.ZERO]]
	elif n.contains("hit"):
		a.length = 0.32
		keys = [[0.0, Vector3(1, 1, 1), Vector3.ZERO], [0.08, Vector3(1.3, 0.72, 1.3), Vector3(0, 0, -0.12)],
			[0.2, Vector3(0.9, 1.12, 0.9), Vector3.ZERO], [0.32, Vector3(1, 1, 1), Vector3.ZERO]]
	elif n.contains("idle"):
		a.length = 1.3
		a.loop_mode = Animation.LOOP_LINEAR
		keys = [[0.0, Vector3(1, 1, 1), Vector3.ZERO], [0.65, Vector3(1.06, 0.92, 1.06), Vector3.ZERO],
			[1.3, Vector3(1, 1, 1), Vector3.ZERO]]
	elif n.contains("walk") or n.contains("jog") or n.contains("run") or n.contains("sprint"):
		# One hop per cycle: crouch, spring up stretched, land squashed.
		var hop := 0.42 if n.contains("walk") else 0.32
		a.length = hop
		a.loop_mode = Animation.LOOP_LINEAR
		keys = [[0.0, Vector3(1.18, 0.82, 1.18), Vector3.ZERO],
			[hop * 0.3, Vector3(0.88, 1.16, 0.88), Vector3(0, 0.22, 0)],
			[hop * 0.55, Vector3(0.95, 1.05, 0.95), Vector3(0, 0.32, 0)],
			[hop * 0.85, Vector3(1.05, 0.95, 1.05), Vector3(0, 0.08, 0)],
			[hop, Vector3(1.18, 0.82, 1.18), Vector3.ZERO]]
	elif n.contains("spell") or n.contains("throw") or n.contains("shoot") or n.contains("cast"):
		# Swell up, then spit forward.
		a.length = 0.7
		keys = [[0.0, Vector3(1, 1, 1), Vector3.ZERO], [0.35, Vector3(1.22, 1.18, 1.22), Vector3.ZERO],
			[0.45, Vector3(0.82, 1.1, 1.3), Vector3(0, 0, 0.12)], [0.7, Vector3(1, 1, 1), Vector3.ZERO]]
	else:
		# The pounce: wind up low, leap forward stretched, land with a splat.
		var heavy := n.contains("heavy") or n.contains("combo") or n.contains("slam")
		var reach := 0.9 if heavy else 0.6
		a.length = 0.95 if heavy else 0.7
		var L := a.length
		keys = [[0.0, Vector3(1, 1, 1), Vector3.ZERO],
			[L * 0.35, Vector3(1.3, 0.7, 1.3), Vector3(0, 0, -0.1)],
			[L * 0.55, Vector3(0.8, 1.25, 0.8), Vector3(0, 0.5 if heavy else 0.35, reach * 0.6)],
			[L * 0.72, Vector3(1.35, 0.68, 1.35), Vector3(0, 0, reach)],
			[L, Vector3(1, 1, 1), Vector3.ZERO]]
	for k in keys:
		a.track_insert_key(sc, k[0], k[1])
		a.track_insert_key(ps, k[0], k[2])
	return a
