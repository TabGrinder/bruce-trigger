# 1.0.4 Companion Edition · candidate


The 1.0.4-fix1 debug APK updates the original Companion debug install. It follows Bruce menu selection over USB for custom themes and for T-Embed firmware 1603cf3. The device subtitle clears on disconnect. Physical retest steps and the original hardware observations are in [Candidate verification](docs/VALIDATION.md).
From **Settings → Companion content**, prepare a card for a specific device. Install Pocket Buffer on Cardputer-ADV, choose among nine keyboard or wheel games, or apply one of eleven themes for ADV or T-Embed Plus. Each install reads the files back. The phone can also open and save short ASCII notes with the editor's limits and newline convention.

The signed 1.0.3 Light APK remains the behavioral reference for USB navigation, capture setup, recovery and scaling. The new debug build installs alongside it. To update an existing production installation, a maintainer must sign the production variant with the same key. The source uses version code 104. This candidate has no production release tag.

[Installation and limitations](docs/INTEGRATIONS.md) · [Acceptance checklist](docs/VALIDATION.md)
