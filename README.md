> Forked from [GeertjanWielenga/netbeans-visual-diff-standalone](https://github.com/GeertjanWielenga/netbeans-visual-diff-standalone)

[![Maven Central](https://img.shields.io/maven-central/v/io.github.nbauma109/netbeans-visual-diff-standalone.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.nbauma109/netbeans-visual-diff-standalone)
[![Maven Release](https://github.com/nbauma109/netbeans-visual-diff-standalone/actions/workflows/maven.yml/badge.svg)](https://github.com/nbauma109/netbeans-visual-diff-standalone/actions/workflows/maven.yml)
[![Github Release](https://github.com/nbauma109/netbeans-visual-diff-standalone/actions/workflows/release.yml/badge.svg)](https://github.com/nbauma109/netbeans-visual-diff-standalone/actions/workflows/release.yml)
[![codecov](https://codecov.io/gh/nbauma109/netbeans-visual-diff-standalone/graph/badge.svg)](https://codecov.io/gh/nbauma109/netbeans-visual-diff-standalone)


NetBeans Visual Diff Standalone
===============================

Use the NetBeans diff component in any Java Swing project ! 

Supports Java syntax coloring and uses Eclipse theme.

![image](https://user-images.githubusercontent.com/9403560/152738948-847f1b5a-8ede-4375-addb-10076b6e743a.png)

GUI regression tests
====================

The JUnit suite creates actual Swing diff windows and drives the navigation, selection,
clipboard and Find actions with AWT Robot. It also checks both source documents, exact
difference counts, scrolling, Java lexer and syntax colors, missing-input recovery,
and repeated comparisons.

On Linux, use a virtual display:

```sh
xvfb-run -a --server-args="-screen 0 1280x1024x24" mvn -Dvisualdiff.gui.required=true test
```

On an interactive desktop, run `mvn -Dvisualdiff.gui.required=true test` (the window needs
focus and Robot uses the system clipboard). Without a display, ordinary `mvn test`
skips the GUI tests. CI requires the GUI suite and runs it separately with light
and dark JD-GUI configuration files. The Surefire reports are retained as artifacts.

License
=======

netbeans-visual-diff-standalone is distributed under [LGPLv3](https://github.com/cismet/netbeans-visual-diff-standalone/blob/dev/LICENSE)
