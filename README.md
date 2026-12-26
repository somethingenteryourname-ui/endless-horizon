# Endless Horizon

A Fabric mod for Minecraft 1.21.11. The render distance slider goes up to **Infinite**, and one command loads all the land around you so there is something to see.

## Install

1. Install Fabric Loader for 1.21.11 and put Fabric API in your `mods` folder.
2. Put `endless-horizon-1.0.0.jar` in there too. Take Bobby out if you have it, they do the same job.
3. Sodium is not required but strongly recommended. With it Infinite reaches up to 256 chunks, without it 64.

## Use

| Command | What it does |
| --- | --- |
| `/loadchunks` | Loads every chunk within 128 chunks (2,048 blocks) of you and turns on Infinite |
| `/loadchunks 200` | The same with your own radius |
| `/loadchunks infinite` | Keeps going outwards until you stop it |
| `/loadchunks pause`, `resume`, `stop` | Controls it |
| `/horizon` | Shows how far you can see and how much memory it takes |
| `/horizon distance infinite` | Sets the render distance (or a number) |
| `/horizon live 12` | How close chunks stay fully live in your own worlds |

`/loadchunks` works in your own worlds, no cheats needed. It keeps going on the pause screen and carries on the next time you open the world.

On servers a client can't make the server create land. There the mod remembers everything you explore and keeps showing it.

## How it stays fast

Only chunks close to you are live. Everything further out is a picture-only copy: caves nobody can see are treated as solid stone, and grass and flowers are left out. When memory runs low the mod stops adding chunks instead of crashing.

## Credits

The way far chunks are kept outside the game's own chunk storage is modelled on [Bobby](https://github.com/Johni0702/bobby) by Johni0702. This mod uses the same license, LGPL-3.0-or-later (see `LICENSE.md`).
