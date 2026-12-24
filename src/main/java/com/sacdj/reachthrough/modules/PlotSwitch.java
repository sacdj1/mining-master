package com.sacdj.reachthrough.modules;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The default of a module's only-on-plot switch (see {@link com.sacdj.reachthrough.OnlyOnPlot}). Put it right after
 * {@link Works}. Without it: on for {@link Works.Where#MiningMasters} modules, off for the rest.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Inherited
public @interface PlotSwitch {
    Mode value();

    enum Mode {
        /** Has the switch, on by default. */
        On,
        /** Has the switch, off by default. */
        Off,
        /** No switch: the module is about getting to the plot, or controls other modules. */
        None
    }
}
