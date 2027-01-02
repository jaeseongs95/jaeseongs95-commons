// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.reachfixture;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Each runnable gets to {@link Target#hit} in one way, but for {@link Never}. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Reach {

    public static final class Target {
        public static void hit() {
            // what is reached
        }
    }

    public static final class Direct implements Runnable {
        @Override
        public void run() {
            Target.hit();
        }
    }

    public static final class ThroughAMethod implements Runnable {
        @Override
        public void run() {
            step();
        }

        private void step() {
            Target.hit();
        }
    }

    public static final class ByAReference implements Runnable {
        @Override
        public void run() {
            Runnable reference = Target::hit;
            reference.run();
        }
    }

    public static final class ByAnAnonymousClass implements Runnable {
        @Override
        public void run() {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Target.hit();
                }
            }).start();
        }
    }

    public static final class Builds {
        public Builds() {
            Target.hit();
        }
    }

    public static final class ByAConstructor implements Runnable {
        @Override
        public void run() {
            new Builds();
        }
    }

    public static class Base {
        public void act() {
            // overridden
        }
    }

    public static final class Sub extends Base {
        @Override
        public void act() {
            Target.hit();
        }
    }

    public static final class ByAnOverride implements Runnable {
        private final Base base;

        public ByAnOverride(Base base) {
            this.base = base;
        }

        @Override
        public void run() {
            base.act();
        }
    }

    public static final class ByAField implements Runnable {
        private final Runnable work;

        public ByAField() {
            work = Target::hit;
        }

        @Override
        public void run() {
            work.run();
        }
    }

    public static final class Never implements Runnable {
        @Override
        public void run() {
            // reaches nothing
        }
    }
}
