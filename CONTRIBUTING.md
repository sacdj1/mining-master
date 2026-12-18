# Contributing to Mining Master

Thanks for wanting to help! Mining Master is made for the **Mining Masters** plot on DiamondFire. Every contribution has to follow the rules below. Pull requests that don't will be closed, however good the code is.

## 1. Follow DiamondFire's rules and the plot's rules

Mining Master is used on someone else's server and someone else's plot, so:

- **Everything must be allowed by DiamondFire's rules.** No feature may give an advantage that DiamondFire doesn't allow, play the game for you, get around anti-cheat, or break the server's terms.
- **Everything must be allowed on the Mining Masters plot.** The plot belongs to its owners, **Synfall** and **StardustGemini**. Their rules for the plot apply to every feature, even ones DiamondFire itself would allow.
- **If you're not sure, ask first.** Ask the plot owners (Synfall / StardustGemini) before you build it, and say in your pull request what they said.
- **The owners can change their minds.** If the plot owners or DiamondFire ask for a feature to be changed or removed, it will be, without discussion.
- **The maintainer decides.** A pull request can be refused if it seems to go against the spirit of these rules, even if it doesn't break one word for word.

## 2. Say where every module works

Each module has a mark in the Asteroid GUI that tells players where it works:

| Mark | Annotation | Means |
|------|------------|-------|
| ⛏ | `@Works(Works.Where.MiningMasters)` | Only does something on the Mining Masters plot (its items, menus, data or plot) |
| 🔥 | `@Works(Works.Where.DiamondFire)` | Works on any DiamondFire plot, but not on other servers |
| *(none)* | `@Works(Works.Where.Anywhere)` | Works on any server |

Two more marks are added automatically, you don't set them: **✔** on modules that work on Mining Masters because Asteroid doesn't block them as cheats (and our own *anywhere* modules), and **✎** on Asteroid modules that Mining Master changes (the Modified category).

Put the annotation right above your module class and pick the **narrowest one that's true**:

```java
@Works(Works.Where.MiningMasters)
public class MyModule extends Module {
```

**The build checks this.** `./gradlew build` fails and names any module without `@Works`.

## 3. Keep it like the rest

- New modules go in the **Mining Master** category (`ReachThroughAddon.CATEGORY`).
- HUD elements are registered in `hud/Huds.register()`.
- Item data comes from DF's `PublicBukkitValues` (see `ItemInfo`), not from guessing names.
- Anything that shows messages on its own goes through `Notices` (so players can turn it off and it can go to the Warnings HUD).
- Build with JDK 25: `./gradlew build`. Test in game before opening a pull request.

## 4. Pull requests

Fill in the checklist in the pull request template. One feature or fix per pull request makes reviewing much easier.
