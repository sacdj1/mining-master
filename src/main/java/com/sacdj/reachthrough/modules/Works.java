package com.sacdj.reachthrough.modules;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Where a module works. EVERY module must have one (the build checks it: see checkModuleWhere in build.gradle.kts),
 * and Module Marks puts the matching mark before its title:
 * <ul>
 *   <li>{@link Where#MiningMasters} ⛏: only does something on the Mining Masters plot (its items, menus, data or plot)</li>
 *   <li>{@link Where#DiamondFire} 🔥: works on any DiamondFire plot, but not on other servers</li>
 *   <li>{@link Where#Anywhere} (no mark): works on any server</li>
 * </ul>
 * Pick the narrowest one that's true. Subclasses inherit it (e.g. every ShovelGuard is MiningMasters).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Inherited
public @interface Works {
    Where value();

    enum Where { MiningMasters, DiamondFire, Anywhere }
}
