# QueueMe

Real-Time Queue & Waiting Line Management. Say goodbye to crowded waiting areas and wasted time. **QueueMe** is a modern, lightweight, and efficient queue-management application designed to digitize waiting lines for local salons, barbershops, cafes, clinics, and service counters.

## Project Overview

QueueMe helps businesses manage live customer queues and waiting lines while giving customers better visibility and smoother check-ins.

- **Languages:** Kotlin (~95%), JavaScript (~5%)
- **Client & Build Setup:** Gradle (`build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradlew`) with an `app` module and `public/assets/aistudio` assets
- **Backend & Rules:** Firebase configuration (`firebase.json`, `firebase-blueprint.json`, `firestore.rules`, `firestore.test.js`)

## Repository Structure

```text
Queueme-test/
├── app/                      # Main application source and resources
├── gradle/                   # Gradle wrapper files
├── public/assets/aistudio/   # Application assets
├── .env.example              # Example environment variable configuration
├── .gitignore                # Git ignore rules
├── build.gradle.kts          # Root Gradle build script
├── settings.gradle.kts       # Gradle project settings
├── gradle.properties         # Gradle build properties
├── gradlew                   # Gradle wrapper script
├── firebase.json             # Firebase project configuration
├── firebase-blueprint.json   # Firebase schema / blueprint definition
├── firestore.rules           # Cloud Firestore security rules
├── firestore.test.js         # Firestore rules / database tests
└── metadata.json             # Project metadata
```
## Getting Started
### Prerequisites
JDK and Android SDK / Gradle (for building the app module via ./gradlew)

Node.js & npm (for running firestore.test.js or Firebase tooling, if applicable)

Firebase CLI (if deploying rules or testing against Firebase)

### Environment Setup
Clone the repository:
git clone git clone https://github.com/54312/Queueme-test.git
cd Queueme-test
Copy .env.example to .env and fill in the required environment values:
cp .env.example .env
### Building & Testing
Build the project with Gradle:
./gradlew build
Run Firestore tests:
npm test
### Contributing
Contributions, issues, and feature requests are welcome. Feel free to open an issue or submit a pull request.
