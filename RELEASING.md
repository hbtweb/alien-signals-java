# Release

No release exists yet, so JitPack is the one way to consume this. The
groundwork is in place, which makes publishing a decision rather than a
project.

## One-time

1. **Verify the namespace.** Claim `io.github.hbtweb` at
   <https://central.sonatype.com/publishing/namespaces>. Central issues a code
   and asks for a public repository under `github.com/hbtweb` named after it,
   which proves control of the account. Verification is per namespace, so it
   covers every future artifact.

2. **Publish a signing key.** Central checks signatures against a public
   keyserver:

       gpg --gen-key
       gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>

3. **Add credentials** to `~/.m2/settings.xml`. Use a Central Portal user
   token, not the account password:

       <servers>
         <server>
           <id>central</id>
           <username>TOKEN_USERNAME</username>
           <password>TOKEN_PASSWORD</password>
         </server>
       </servers>
       <profiles><profile><id>gpg</id><properties>
         <gpg.keyname>KEY_ID</gpg.keyname>
       </properties></profile></profiles>

## Each release

    mvn -Prelease clean deploy

Builds the jar, sources jar, and javadoc jar. Signs all three and uploads the
bundle. `autoPublish` is off, so it waits in the portal for a manual look.

**Central releases are permanent.** You can't delete or overwrite one, only
supersede it with a higher version. CI builds all three artifacts on every
push, so a broken javadoc surfaces before the version number burns.

Then tag:

    git tag -a v3.2.1 -m "3.2.1" && git push origin v3.2.1

The version tracks upstream npm, so the next release is whatever version of
`alien-signals` gets ported, not a semver bump of this artifact.
