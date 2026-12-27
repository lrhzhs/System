"""All scenes by the name of their folder in the app."""
import cozy, lake, magic, nature, village, wonder

SCENES = dict(
    lake=lake.build, village=village.build, magic=magic.build,
    forest=nature.forest, night=nature.night, ocean=nature.ocean, aurora=nature.aurora, snow=nature.snow, autumn=nature.autumn, lavender=nature.lavender, desert=nature.desert,
    cabin=cozy.cabin_in_snow, campfire=cozy.campfire, window=cozy.window, lanterns=cozy.lanterns, sakura=cozy.sakura,
    city=wonder.city, nebula=wonder.space, underwater=wonder.underwater,
)
