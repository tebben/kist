# Natural Earth (public domain)

`app/src/main/assets/map/land.geojson` and `borders.geojson` are the Natural Earth 1:50m
`ne_50m_land` and `ne_50m_admin_0_boundary_lines_land` layers, with coordinates rounded to 3 decimals
and properties dropped. They draw the built-in map base (coastlines and country borders) when online
map tiles are off (ADR 0017).

Source: https://www.naturalearthdata.com/ (via github.com/nvkelso/natural-earth-vector).
Natural Earth is in the public domain: https://www.naturalearthdata.com/about/terms-of-use/
