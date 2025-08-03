# 🧰 Graphed CLI

**One Command. Instant Test Dashboard.**
Automate your test metrics reporting with a simple CLI. Turn JUnit, TestNG, Cucumber, and Allure results into Grafana dashboards in seconds.

![Dashboard Overview](img/dashboard01.png)
---
## 🚀 Features
- 📈 Visualize TestNG, Allure, JUnit, and Cucumber test results.
- 🧪 See stats, flaky tests, top failing test cases, time saved, and more.
- 📊 Auto-push metrics to InfluxDB.
- 📡 Provision Grafana dashboards instantly via Docker.
---
## 📦 What's Inside
- `graphed-cli-1.0.0.jar` — the CLI tool.
- `docker-compose.yml` — starts InfluxDB + Grafana.
- `.env` — user-editable credentials for Docker.
- `sample-reports/` — a folder with example test result files.
- `Grafana Dashboard` — a ready to use Test Automation Grafana Dashboard.
- `README.md` — this file.
---
## ✅ Prerequisites
### 1- ☕ Java 17+
- Graphed CLI is built with Java 17.
- To verify your Java version:
```bash
java -version
```
### 2- 🐳 Docker
- Graphed CLI uses Docker to run InfluxDB and Grafana for local metrics visualization.
- To check if Docker is installed and running:
```bash
docker --version
docker info
```
---
## ⚙️ Quick Start example using Windows CMD
### Step 1
- Download and unzip the folder **graphed-cli.zip** which's at the root of the project.
---
### Step 2
- Access Graphed CLI unzipped folder and open CMD inside it, then run the below command to start **Grafana** and **InfluxDB** Containers:
```bash
docker-compose up -d
```
- Docker will pull the necessary images and start the containers, network, and volumes automatically. and the output should look like this:
---
![Dashboard Overview](img/dashboard03.png)
### Step 3
- Edit `.env` with your own credentials if needed. Default values are included for local use.
---
### Step 4
- Go to http://localhost:3000/login
- Enter the same username and password configured for Grafana in the .env file.
- After logging in, click the left menu, then click Dashboards.
- Click **Test Automation Overview** Dashboard and you should see an empty dashboard like the below one:
---
![Dashboard Overview](img/dashboard04.png)
---

### Step 5
- We have included some sample reports to simulate the same reports you get from Cucumber, TestNG, JUnit, and Allure.
- Use these files to test the CLI without setting up your own test suite:
  - ✅ TestNG — `testng-results.xml`
  - ✅ JUnit — `junit-results.xml`
  - ✅ Cucumber — `cucumber.json`
  - ✅ Allure — `allure-results/*.json`


- you can use any of the commands below **after editing** any required path:
```bash
# Push TestNG Results
java -jar graphed-cli-1.0.0.jar push-metrics --from-testng sample-reports/testng-results.xml --tags env=test,branch=main,build=1 --token my-secret-token --real
```
```bash
# Push Cucumber Results
java -jar graphed-cli-1.0.0.jar push-metrics --from-cucumber sample-reports/cucumber.json --tags env=staging,branch=dev,build=42 --token my-secret-token --real
```
```bash
# Push JUnit Results
java -jar graphed-cli-1.0.0.jar push-metrics --from-junit sample-reports/junit-results.xml --tags env=qa,branch=release,build=99 --token my-secret-token --real
```
```bash
# Push Allure Results
java -jar graphed-cli-1.0.0.jar push-metrics --from-allure sample-reports/allure-results --tags env=prod,branch=main,build=202 --token my-secret-token --real
```
- After using 1 or more of the previous commands, your dashboard will immediately start populating data:
---
![Dashboard Overview](img/dashboard05.png)
---
## 📝 Important Notes
- Any Allure report should end with **-result.json**
- If you made changes to the Dashboard Panels and would like to reset it, use the command below:
```bash
docker restart grafana
```
- The below command will stop the containers:
```bash
docker-compose down
```
- 🚫 The below command will remove the Volumes, that means deleting all stored data and you will have an empty dashboard, so never use if in production environment unless you have a backup:
```bash
docker-compose down -v
```
- Using any of the two previous command will require starting the containers again using the below command:
```bash
docker-compose up -d
```
- You'll see several filters at the top of the dashboard, The data shown in the dashboard will always be based on the selected filter.
- The filters Branch, Build, and Environment will be populated from the **--tags** option like this **env=prod,branch=main,build=202**
- 🔄 Always refresh Grafana to see recently added items to the Filters.
- ❌ If you will use this command in a pipeline, do not use the **--token** nor the **--license** tags directly but always mask them so they don't appear in pipeline logs. 
