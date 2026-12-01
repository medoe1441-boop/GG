Mace Swap (Fabric, Minecraft 26.2, client-only)

Build (needs Java 25 + Gradle 9.4 or newer):
  gradle build
The jar will be in build/libs/ (use the one WITHOUT "-sources").

Or: upload this folder to a GitHub repo -> Actions tab -> Build -> download "maceswap-jar".

Put the jar in your .minecraft/mods folder (Fabric Loader + Fabric API required).
Change distances in src/main/java/com/example/maceswap/MaceSwapMod.java.
