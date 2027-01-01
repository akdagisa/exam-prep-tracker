# Changelog

Main steps of the project, by date. Details are in the commit history.

## 2027-01-02
- A study timer left running can be finished with the real end time
- Saved study sessions can be edited
- Mock exams are compared only with exams of the same type
- "Page not found" screen for unknown addresses
- Today's tasks are first on the dashboard and can be started from there
- The running timer is visible on every page
- Weekly repeating tasks; a task can be deleted together with the same task in later weeks
- Topics are shown as cards on phones
- "Next topics" suggestions that work without any study data
- Review sessions move the topic's review calendar forward
- Separate nets for the two exam sections (GY/GK) and optional target nets (Flyway V7, backup format 3)
- Study roadmap: spreads topics over the weeks up to a target date, turns the next two weeks into tasks and forecasts the rest (Flyway V8, backup format 4)
- The roadmap renews itself once a day: missed days, early finishes and hard reviews are rescheduled, with a summary, undo and pause
- Topics marked weak in mock exams get extra practice in the roadmap; the finish date is also estimated from the real pace and shown on the dashboard

## 2026-12-27
- Error messages for timer cancel and calendar deletes that used to fail silently
- Remaining English interface texts translated into Turkish
- Backend tests and frontend build run on GitHub Actions for every push

## 2026-12-24
- New general name, "Sınav Hazırlık Takip" (Exam Preparation Tracker); KPSS stays as the first supported exam
- Public read-only demo, built and published with GitHub Actions
- English introduction, new screenshots including phone width

## 2026-12-22
- Login, login throttling and password reset (Flyway V5)
- Multiple accounts with invite codes and per-user data isolation (Flyway V6)
- Docker package for running on a server, and a tool for moving data to a cloud database

## 2026-12-19
- Daily quote module (Flyway V4)
- Ready-made topic template with preview and import
- Local network lockdown, generated database password, backups to a chosen folder

## 2026-12-18
- Requirement analysis, system design and first database schema (Flyway V1)
- Subjects, topics, study plan, study timer, mock exams and dashboard
- Spaced repetition and weak-topic analysis (Flyway V2)
- Calendar, milestones, weekly and monthly reports (Flyway V3)
- Full backup and restore, CSV export
- Local AI coach and quick logging through Ollama
- One-click start on Windows, installable app (PWA)
