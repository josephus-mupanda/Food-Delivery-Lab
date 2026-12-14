# PostgreSQL with our init script built in.
# Every *.sql file in /docker-entrypoint-initdb.d runs once, the first time the data volume is empty.
# (Copying it into the image, instead of mounting it from the host, also works on Docker Toolbox / VMs.)
FROM postgres:16-alpine
COPY init-databases.sql /docker-entrypoint-initdb.d/init-databases.sql
