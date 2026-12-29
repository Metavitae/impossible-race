# What the Final needs (shared by make_bank.py and make_bank_es.py): its own lines, and which of the usual groups can be heard in it.
# The Final is always under Umbra (Sun 5) on the planet Final, so the other Suns' groups, the other planets and the ghost run are left out.
import re
OTHER = re.compile(r"^(sun_[0-4]|mid_[0-4]|wind.*|tail.*|head|burst|slide|ice_spin|ice_cost|twins.*|start_ghost|bye|invite|hot|overheat|cooled|engine_back|heat_cost|cool_gain|rival_hot)$")
ONLY = {"captain", "captain_you", "captain_cheer", "bye_gp", "invite_gp", "line"}      # only ever said excited: no need of a calm version
# two lines that make no sense in the last race (Commentary.start skips them too)
SKIP = {"First across the line! The Star Captain is watching!", "P{n}. There's always the next planet.", "¡Cruzas la meta antes que nadie! ¡El Capitán Estelar te está mirando!", "P{n}. Siempre queda el próximo planeta."}
def lines(H, usual, final):
    """each line of the bank: group, who, mood, text, heard in a normal race, heard in the Final"""
    for f, own in ((usual, False), (final, True)):
        for l in open(f"{H}/{f}", encoding="utf-8"):
            if l.startswith("#") or not l.strip(): continue
            g, who, mood, text = l.rstrip("\n").split("|"); g, _, rg = g.partition(" "); a, b = map(int, rg.split("-")) if rg else (0, 0)
            yield ("final_" + g if own else g), a, b, who, mood, text, not own and g not in ONLY, own or (not OTHER.match(g) and text not in SKIP)
