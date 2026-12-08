# Hosting another site on the same server

Barabar's Nginx is the only thing listening on ports 80 and 443, so a second project on the
same server has to be reached through it. This folder is how: any `*.conf` file placed here
on the server is loaded by Nginx beside Barabar's own configuration. The folder is empty in
the repository and `*.conf` files in it are ignored by Git, because they describe one
particular server, not Barabar.

What the other project needs:

1. **Its own name**, for example `other.example.com`, with a DNS A record pointing at this server.
2. **Its own Compose project**, whose web-facing container joins the network `barabar-sites`
   (declared `external: true` on its side) and publishes no ports. That network holds
   Barabar's Nginx and nothing else of Barabar: the other project cannot reach Barabar's
   MySQL or backend, and Barabar cannot reach its database.
3. **Its own certificate**, requested through Barabar's certbot container. The challenge is
   answered by Barabar's port 80 server, so this works before any file is placed here:

   ```
   docker compose -f docker-compose.prod.yml run --rm --entrypoint certbot certbot certonly \
       --webroot -w /var/www/certbot -d other.example.com \
       --email <address> --agree-tos --no-eff-email --non-interactive
   ```

   Renewal is then automatic, like Barabar's own.
4. **A file here**, `other.conf`, with a port 80 server that redirects to HTTPS and a port 443
   server that proxies to the container. Two rules keep Barabar safe from the other site:

   - Name the container through a variable with Docker's resolver, so that Nginx still
     starts when the other project is stopped:

     ```
     resolver 127.0.0.11 valid=30s;
     set $upstream http://other-app:8080;
     proxy_pass $upstream;
     ```

     A plain `proxy_pass http://other-app:8080;` makes Nginx refuse to start, and takes
     Barabar down with it, whenever that name cannot be resolved.
   - Read the certificate straight from `/etc/letsencrypt/live/other.example.com/`, and only
     add the file after the certificate exists: Nginx also refuses to start if a certificate
     file is missing.

5. Check and load it: `docker compose -f docker-compose.prod.yml exec web nginx -t`, then
   `... exec web nginx -s reload`.

Memory is the limit on a small server. Measure with `docker stats` before adding a project.
