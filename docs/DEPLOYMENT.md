# Deploying Barabar

This guide takes a fresh Linux server to a running Barabar at `https://<your domain>`. It assumes no knowledge of the project beyond this page. Budget about an hour, most of it waiting.

## What you end up with

One server running five containers, started from `docker-compose.prod.yml`:

| Container | What it does | Reachable from the internet |
|---|---|---|
| `web` | Nginx. Serves the web app, passes `/api` to the backend, terminates HTTPS | Yes, ports 80 and 443 |
| `backend` | The Spring Boot API, production profile | No |
| `mysql` | MySQL 8, data in a Docker volume | No |
| `certbot` | Renews the HTTPS certificate | No |
| `backup` | Dumps the database every night | No |

Only `web` publishes ports. The backend believes one address when it says who a visitor is: the `web` container's, which is fixed in the Compose file.

## What you need first

| Thing | Notes |
|---|---|
| A server | Any Linux VPS with a public IPv4 address. 1 vCPU and 2 GB of memory are enough; with 1 GB, add swap. Ubuntu 24.04 LTS is assumed below |
| A domain name | One you can add a DNS record to. A subdomain such as `barabar.example.com` is fine |
| An email sending account | SMTP details from an email provider: host, port 587, user name, password, and a sender address the provider lets you use. A transactional provider (Brevo, Mailgun, Amazon SES, Resend and the like, most with a free tier) delivers far more reliably than a personal mailbox |
| Optional: a Google OAuth client ID | Only for "Continue with Google". See step 3 |

## 1. Point the domain at the server

At your DNS provider, add an `A` record for the name you chose, pointing at the server's public IPv4 address. If the server has IPv6 and you add an `AAAA` record, make sure port 80 and 443 are open over IPv6 too; if unsure, add only the `A` record.

Check from your own computer (it can take a few minutes to appear):

```
nslookup barabar.example.com
```

## 2. Prepare the server

Log in over SSH, then:

```
# Docker, from Docker's own repository (https://docs.docker.com/engine/install/ubuntu/)
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER      # then log out and in again

# Firewall: SSH and the web, nothing else
sudo ufw allow OpenSSH
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable
```

Docker publishes container ports past `ufw`, which is why it matters that the Compose file publishes only 80 and 443. Do not add `ports:` to the `mysql` or `backend` services.

Get the code:

```
git clone https://github.com/<owner>/barabar.git
cd barabar
```

## 3. Fill in the settings

```
cp .env.example .env
chmod 600 .env
nano .env
```

Every value is explained in the file. In short:

| Setting | Value |
|---|---|
| `DOMAIN` | The name from step 1, with no `https://` |
| `LETSENCRYPT_EMAIL` | Where certificate expiry warnings should go |
| `DB_PASSWORD`, `DB_ROOT_PASSWORD` | Two different values from `openssl rand -base64 32` |
| `JWT_SECRET` | A value from `openssl rand -base64 48` |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `MAIL_FROM` | From your email provider |
| `GOOGLE_CLIENT_ID` | Empty, unless you want Google sign-in |

Choose the two database passwords before the first start. MySQL reads them once, when its data volume is created; changing them in `.env` later does not change them in the database.

**Google sign-in (optional).** In the Google Cloud console, create an OAuth client ID of type "Web application", add `https://<your domain>` under "Authorised JavaScript origins", and put the client ID in `GOOGLE_CLIENT_ID`. Leave it empty and the Google button simply does not appear.

**The contact address** shown on the Privacy and Terms pages is not in `.env`. It is in `frontend/.env.production` in the repository (`VITE_CONTACT_EMAIL`), because it is built into the web app. Change it there and rebuild if it should be different.

## 4. Start it

```
docker compose -f docker-compose.prod.yml up -d --build
```

The first build takes several minutes. When it returns:

```
docker compose -f docker-compose.prod.yml ps
```

All five services should be `Up`, with `mysql`, `backend` and `web` showing `(healthy)` within a minute or two. If the backend keeps restarting, a setting is missing or wrong, and its log says which:

```
docker compose -f docker-compose.prod.yml logs backend | tail -n 40
```

At this point the site answers at `https://<your domain>` with a temporary self-signed certificate, so a browser shows a warning. That is expected until the next step.

## 5. Get the real certificate

Try it against Let's Encrypt's test service first. This catches a DNS or firewall mistake without using up the real service's weekly allowance:

```
bash deploy/issue-certificate.sh --staging
```

If that ends with "Done", request the real one. Running it means you agree to the [Let's Encrypt Subscriber Agreement](https://letsencrypt.org/repository/):

```
docker compose -f docker-compose.prod.yml run --rm --entrypoint certbot certbot delete --cert-name "$(grep ^DOMAIN= .env | cut -d= -f2)" --non-interactive
bash deploy/issue-certificate.sh
```

Open `https://<your domain>` in a browser: no warning, and a padlock. Renewal is automatic from here: the `certbot` container renews the certificate when it has 30 days left, and Nginx picks the new one up within twelve hours.

## 6. Check it from the outside

From your own computer, in a clone of the repository (Git Bash on Windows works):

```
bash deploy/smoke-test.sh https://barabar.example.com
```

It checks about thirty things a visitor's browser would see: that plain HTTP redirects, that the certificate is trusted, the security headers, that the API documentation and development sample accounts are absent, and so on. It changes nothing. It should end with "All checks passed."

Two things it cannot check from outside, to confirm by hand:

1. **MySQL is not reachable.** From your own computer: `nc -vz <your domain> 3306` (or `Test-NetConnection <your domain> -Port 3306` in PowerShell) must fail or time out. Same for port `8080`.
2. **Real email arrives.** Register on the site with an address you can read. The verification email should arrive within a minute; click its link. Then use "Forgot password?" and check that email too. If nothing arrives, look at `docker compose -f docker-compose.prod.yml logs backend | grep -i email` and at your provider's sending log. Mail landing in spam usually means the sender domain lacks the SPF and DKIM records your provider asks for.

Then walk the core journey once: create a circle, add a person, add an expense, settle up.

## 7. Backups

The `backup` container writes a compressed dump of the whole database to the `backups/` folder beside the Compose file every night at 02:30 Indian time (21:00 UTC), and deletes dumps older than 30 days.

Take one now and prove that it restores:

```
docker compose -f docker-compose.prod.yml exec backup bash /usr/local/bin/backup.sh once
sudo ls -lh backups/
bash deploy/restore.sh check barabar-<date>-<time>.sql.gz
```

`restore.sh check` loads the dump into a scratch database, prints a row count for every table next to the live one, and removes the scratch database again. It never touches live data. It should end with "CHECK PASSED".

Things to know:

- **The dumps hold everybody's data.** They are readable by root only. Copy them off the server regularly (a server that dies takes its own backups with it), and only to somewhere as well protected as the server.
- **Do not keep them longer than 30 days,** on the server or anywhere you copy them to. The Privacy page tells users that erased information leaves the backups within 30 days.
- **To really restore** (this replaces the live database and loses everything since the dump): `bash deploy/restore.sh replace barabar-<date>-<time>.sql.gz`. It asks for confirmation and takes a safety dump of the current state first.

## Day to day

| Task | Command (in the `barabar` folder on the server) |
|---|---|
| Update to the latest code | `git pull && docker compose -f docker-compose.prod.yml up -d --build` |
| See what is running | `docker compose -f docker-compose.prod.yml ps` |
| Read the backend log | `docker compose -f docker-compose.prod.yml logs --tail 200 backend` |
| Restart everything | `docker compose -f docker-compose.prod.yml restart` |
| Stop everything (data is kept) | `docker compose -f docker-compose.prod.yml down` |

Database changes are applied automatically when the backend starts (Flyway). Take a backup before an update that includes one.

Never run `down --volumes` on the server: `--volumes` deletes the database.

**Changing `JWT_SECRET`** signs everybody out; do it if you suspect the secret leaked. **Changing the domain** means changing `DOMAIN`, pointing DNS at the server, `up -d --build`, and running step 5 again.

### What runs on its own

| When | What |
|---|---|
| Every night, 00:30 Indian time | Repeating expenses that are due are created |
| Every night, 02:30 | Database backup; dumps older than 30 days are deleted |
| Every night, 03:15 | Circles deleted more than 30 days ago are erased for good, with expired sign-in tokens, emailed links and invitations |
| Twice a day | Certificate renewal check; Nginx reloads to pick up a renewed certificate |
| At every start of the backend | The first and third of these also run, to catch up on anything missed while it was down |

## Trying the whole thing on your own computer first

`deploy/rehearse.sh` builds the same images and starts the same Compose file on your machine, with a self-signed certificate for `localhost` and a local mail catcher in place of a real email provider. It then runs the outside checks, sends a real email over SMTP, checks that the backend and MySQL cannot be reached directly, takes a backup and restores it.

```
bash deploy/rehearse.sh           # run everything, then remove it again
bash deploy/rehearse.sh --keep    # leave it running at https://localhost
```

It needs Docker, and ports 80 and 443 free. CI runs it on every push.

## If something is wrong

| Symptom | Likely cause |
|---|---|
| `up` stops with "Set X in .env" | That setting is empty in `.env` |
| The backend restarts in a loop; its log says "these settings are missing" | The same, for a setting Compose could not check |
| The backend log says "Access denied for user 'barabar'" | `DB_PASSWORD` was changed after the first start. Put the original back, or change the password inside MySQL as well |
| Emails fail with `MailAuthenticationException` although the SMTP user and password are right | Some providers accept mail only from approved addresses. Brevo answers "Unauthorized IP address" until the server's public IP is added under Security, Authorized IPs in the Brevo account |
| `issue-certificate.sh` fails with "unauthorized" or "connection refused" | The DNS record does not point here yet, or port 80 is closed in the provider's firewall |
| The browser still warns about the certificate after step 5 | The staging certificate is still in place: run the `certbot delete` line of step 5, then `issue-certificate.sh` again |
| Signing in works but you are signed out on every reload | The site is being opened under a name other than `DOMAIN`, or over plain HTTP by some other proxy |
| Everyone is rate-limited together ("Too many attempts") | Something else sits in front of Nginx (a load balancer or CDN), so every visitor arrives from its address. That set-up needs `TRUSTED_PROXIES` and the Nginx configuration extended deliberately; see ARCHITECTURE.md section 6.5 before touching either |
