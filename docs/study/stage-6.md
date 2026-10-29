# Stage 6 — Docker

## Image vs container

An **image** is the immutable filesystem template (layers + metadata). A **container** is a running (or stopped) instance of that image with its own process tree and writable layer.

## Multi-stage builds and why

The Dockerfile builds with a Maven+JDK image, then copies only the JAR into a slim JRE image. Build tools and source never ship in the runtime image, which keeps it smaller and reduces attack surface.

## What `depends_on` with a healthcheck solves

`depends_on: condition: service_healthy` waits until MySQL passes `mysqladmin ping`, not merely until the container process starts. That avoids the app racing Flyway against a half-ready database.

## Why not run as root

Containers that run as root make host breakout and misconfiguration more dangerous. The runtime stage creates a non-root `app` user and switches to it before starting Java.

## Interview questions

**Q1: Image vs container?**  
Image = blueprint; container = running instance of that blueprint.

**Q2: Why multi-stage Docker builds?**  
Compile in a fat toolchain image; run from a minimal JRE image without Maven/source.

**Q3: Why healthcheck + depends_on?**  
So dependents wait for readiness (MySQL accepting connections), not just process start.
