@echo off
chcp 65001 >nul
echo Starting LemonC Teaching Studio v2.0...
java -cp "target\classes;jars\maven-repo\com\jasmin\jasmin\1.0\jasmin-1.0.jar" site.ilemon.studio.StudioServer %*
