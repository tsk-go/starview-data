# ZeroG modules by tsk-go

For [StarPilot](https://github.com/StarPilotHQ/StarPilot) with ZeroG. In Galaxy, while parked: **ZeroG > Sources > Add source**, GitHub, `tsk-go/starview-data@zerog`.

## Deja Vu: Boss Fight

![Deja Vu: Boss Fight](modules/deja-vu/files/pictures/1-cover.png)

Your comma remembers every place where you had to take over and turns it into a boss with three hearts. Each drive StarPilot gets past one by itself is a hit. Three hits and it's beaten. After an update you see which bad spots are really fixed.

- It only watches. No steering, no pedals, no Konik, no Panda firmware.
- Taking over is always right: it counts as a save for you, and nothing shows up while you are busy.
- Places stay on your comma. Galaxy and the screen only get names, hearts and distances.
- The card stands still and makes room for alerts, blinkers and your own widgets.
- Settings: card, side, sounds, silly names, Home screen card.

It works while StarPilot is engaged. ZeroG doesn't tell modules about Always On Lateral or the blinkers yet, so those takeovers are missed.

![Meet your bosses](modules/deja-vu/files/pictures/3-bosses.png)

Experimental. Tried on recorded drives, not on the road yet.

## For developers

`sounds.py` makes the sounds, `art/pictures.py` draws the logo, the pictures and the bosses. `python3 -m pytest tests` plays the game on made-up drives. `zerog.json` comes from `catalog.py` in the [ZeroG example repo](https://github.com/firestar5683/ZeroG): run it again after every change.
