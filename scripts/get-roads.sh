#!/bin/bash
# UK speed cameras and main roads from OpenStreetMap, saved as roads.osm.pbf.
set -e
sudo apt-get update -q && sudo apt-get install -yq osmium-tool
pip install -q osmium
base=https://download.geofabrik.de/europe
curl -fsSL --retry 6 --retry-delay 30 --retry-all-errors -o uk.osm.pbf $base/united-kingdom-latest.osm.pbf ||
  curl -fsSL --retry 6 --retry-delay 30 --retry-all-errors -o uk.osm.pbf $base/great-britain-latest.osm.pbf
roads=motorway,motorway_link,trunk,trunk_link,primary,primary_link,secondary,secondary_link,tertiary,tertiary_link,unclassified,residential,living_street
osmium tags-filter --overwrite -o roads.osm.pbf uk.osm.pbf n/highway=speed_camera r/enforcement=maxspeed w/highway=$roads
rm -f uk.osm.pbf
