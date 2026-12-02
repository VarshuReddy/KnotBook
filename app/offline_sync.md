# **KnotBook Android: Offline Project Sync**

## _Overview_

KnotBook supports creating a project while the device is offline. The
project is saved locally in Room and displayed in the Projects screen
with a pending-sync state. When a network connection becomes available,
WorkManager runs a background worker that sends the saved project to the
backend.

This offline flow is intentionally limited to project creation.
Other operations, such as fetching projects, tracking time, adding
notes, and uploading photos, require an internet connection.

The implementation uses:
- Room to persist projects waiting to be uploaded.
- WorkManager to schedule and execute background synchronization.
- NetworkMonitor to determine whether the device currently has a
  connection.
- Retrofit to call the backend API.
- Hilt to provide dependencies to the worker.
- Request IDs to make project creation idempotent and prevent
  duplicate projects when an upload is retried.
1. End-to-end flow
When the user creates a project
1. ProjectRepositoryImpl.createProject() generates a UUID request ID.
2. The repository checks the current network state through
   NetworkMonitor.
3. If the device is offline:
   - The CreateProjectRequest is serialized to JSON.
   - A PendingProjectEntity is inserted into Room.
   - The project is returned to the UI as saved offline.
   - ProjectSyncScheduler.scheduleSync() schedules a worker.
4. If the device is online:
   - The repository sends the request to the backend with the request
     ID in the X-Request-Id header.
   - If the request fails because of an IOException, the same
     request and request ID are saved locally for later
     synchronization.
   - Other HTTP errors are not treated as offline failures and should
     be surfaced to the caller.
When synchronization runs
1. WorkManager waits until the network constraint is satisfied.
2. ProjectSyncWorker.doWork() reads locally queued projects from
   Room.
3. Each project is marked SYNCING.
4. The worker reconstructs the original request from the stored JSON.
5. The worker sends the request to the backend using the stored request
   ID.
6. On success, the local pending record is deleted.
7. On a temporary network or server error, the record is returned to
   PENDING and WorkManager retries.
8. On a permanent request error, the record is marked FAILED.
9. If authentication has expired, the worker attempts to refresh the
   session and retries the same request once.
2. Main components and responsibilities

###   Component                           Responsibility

  PendingProjectEntity              Stores a project that has not yet
synchronized.

  PendingProjectDao                 Inserts, queries, updates, and
deletes pending project records.

  KnotBookDatabase                  Provides the Room database
containing pending projects.

  DatabaseModule                    Provides the Room database and DAO
through Hilt.

  NetworkMonitor                    Exposes the current network
connectivity state.

  ProjectSyncScheduler              Enqueues unique WorkManager sync
work with a network constraint.

  ProjectSyncWorker                 Reads pending projects and uploads
them to the backend.

  ProjectRepositoryImpl             Chooses between online creation and
local offline storage.

  ProjectViewModel                  Combines server projects with
locally pending projects for the
UI.

  ProjectCard                       Displays the project's sync state
and any available retry action.

  AuthRepository                    Refreshes the authentication
session when an upload receives
HTTP 401.
AuthViewModel                     Resumes auth-blocked project
synchronization after a successful
login.
3. Room: local persistence
PendingProjectEntity
The entity represents a project waiting to be synchronized.

Fields used by the offline flow:
  Field                               Purpose
  localId                           Local Room primary key. Used to
identify and update the pending
record.

  title                             Project title, also useful for
displaying the pending project.

  category                          Project category.

  status                            Project status selected by the
user.

  requestJson                       Serialized CreateProjectRequest,
preserving the data needed for
upload.

  requestId                         UUID sent to the backend as
X-Request-Id. It must remain the
same across retries.

  syncStatus                        Current local synchronization
state.
createdAt                         Timestamp used to order pending
projects.
A pending project is assigned a temporary UI ID derived from its local
ID, commonly -localId. This distinguishes it from server-created
project IDs.
PendingProjectDao
The DAO is the only layer that directly performs the Room queries for
pending projects.

### Methods:
- insert(project)
  - Inserts a newly created offline project.
  - Returns the generated local Room ID.
- getAllPendingProjects()
  - Returns a Flow of locally stored pending records.
  - The Projects UI can observe this flow to reflect local changes.
- getProjectsToSync()
  - Returns records with status PENDING or SYNCING.
  - Including SYNCING allows a later worker run to recover a
    record if the app or worker stopped during an upload.
- updateSyncStatus(localId, status)
  - Changes a project's synchronization state, for example from
    PENDING to SYNCING, or from SYNCING to FAILED.
- updateRequestId(localId, requestId)
  - Persists a request ID for a record that does not have one.
  - This is useful for older local records created before request
    IDs were added.
- delete(localId)
  - Removes the local pending record after the backend confirms
    successful creation.
- resetFailedProjects()
  - Changes FAILED records back to PENDING when the user
    requests a retry.
- resetAuthBlockedProjects()
  - Changes NEEDS_AUTH records back to PENDING after the user
    logs in again.
Room migration
The pending-project table was extended to store requestId. Because the
database may already contain offline records, the schema change must use
a Room migration rather than destructive migration.

The migration adds a non-null text column with a default empty string.
The worker can generate and persist a UUID for any older record whose
request ID is blank.

Keep the existing database name knotbook_databse when changing the
database version. Changing the name would create a different database
and make existing pending records appear to be missing.
4. Repository: online and offline creation
ProjectRepositoryImpl.createProject(request)
This is the decision point for project creation.

### Expected behavior:
1. Generate one UUID request ID for this create operation.
2. Check NetworkMonitor.
3. If offline, call the local-save path with the request and that
   request ID.
4. If online, call the backend with that request ID.
5. If the online request fails with an IOException, save the request
   locally using the same request ID.
6. Do not silently convert validation errors or other permanent HTTP
   errors into offline records.
Using the same ID for the online attempt and its local retry matters.
The server may have committed the project even if the response was lost.
Reusing the ID lets the server recognize the retry as the same create
operation.
Local-save helper
The local-save helper:
- Converts the request to JSON.
- Creates a PendingProjectEntity.
- Inserts it using PendingProjectDao.insert().
- Schedules synchronization using
  ProjectSyncScheduler.scheduleSync().
- Returns a result that tells the UI the project was saved offline,
  including its local ID.
resumeProjectsAfterLogin()
This repository method is called after a successful login.

It:
1. Resets records in NEEDS_AUTH to PENDING.
2. Schedules project synchronization again.
It does not upload projects itself. WorkManager performs the upload.
Retry methods
retryFailedProjects() resets permanent-failure records to PENDING
and schedules another sync attempt. The UI can call this when the user
taps Retry on a failed project.
5. WorkManager scheduling
ProjectSyncScheduler.scheduleSync()
This method creates and enqueues a OneTimeWorkRequest for
ProjectSyncWorker.

The request has:
- A NetworkType.CONNECTED constraint, so WorkManager waits for
  network connectivity.
- Exponential backoff, with an initial delay of 30 seconds for
  retries.
- A unique work name, project_sync, so project sync jobs are
  coordinated rather than independently scheduled without control.
The scheduler uses ExistingWorkPolicy.APPEND_OR_REPLACE. New work is
appended to an existing unfinished chain, or replaces a completed/failed
chain as appropriate.
ProjectSyncScheduler.observeSyncWork()
This exposes WorkManager's state for the unique project_sync work as a
Flow of WorkInfo records.

The ViewModel can observe this flow and refresh the Projects screen
after synchronization work finishes.
Why use WorkManager?
WorkManager is appropriate because synchronization should survive
ordinary app navigation and process restarts, and should wait for
network connectivity rather than repeatedly trying while offline. It is
not a guarantee that a job runs at an exact time; Android controls when
constrained background work can execute.
6. ProjectSyncWorker
ProjectSyncWorker extends CoroutineWorker and performs the actual
upload.

It receives its dependencies through Hilt assisted injection:
- PendingProjectDao
- ProjectApi
- AuthRepository
doWork()
The worker follows this sequence:
1. Calls getProjectsToSync() to get PENDING and recoverable
   SYNCING records.
2. Returns Result.success() immediately if there is nothing to
   upload.
3. Ensures each record has a request ID. If it is blank, the worker
   generates a UUID and saves it before making the API call.
4. Deserializes requestJson into CreateProjectRequest.
5. Marks the record SYNCING.
6. Calls ProjectApi.createProject(requestId, request).
7. Deletes the local record after a successful response.
Handling errors
  Situation               Local status            Worker result /
behavior
  API call succeeds       Record deleted          Continue to next
project

  Network IOException   PENDING               Result.retry()

  HTTP 408 or 429         PENDING               Result.retry()

  HTTP 5xx                PENDING               Result.retry()

  Permanent client error, FAILED                Continue to next
such as invalid request                         project
data                                            

  HTTP 401, refresh       Record deleted          Continue to next
succeeds, retry                                 project
succeeds                                        

  HTTP 401, refresh token NEEDS_AUTH            Stop; wait for login
invalid                                         

  HTTP 401, refresh       PENDING               Result.retry()
temporarily cannot
complete                                        
Unexpected              FAILED                Continue to next
project-level error                             project
CancellationException should be rethrown rather than treated as a
permanent project failure. This allows WorkManager cancellation to
behave correctly.
Why include SYNCING in the query?
A worker may be stopped after changing a record to SYNCING but before
deleting it. Querying both PENDING and SYNCING allows a future
worker to try again.

The request ID makes that retry safe if the backend already created the
project before the earlier worker stopped.
7. Request ID and backend idempotency
Android request
Every create operation has a UUID request ID. Android sends it in the
request header:

X-Request-Id: <UUID>

The same ID is stored in Room and reused for every retry of that create
operation. A new user-initiated project creation gets a new ID.
Backend behavior
The backend stores the request ID with the project and scopes uniqueness
to the user, using a unique constraint on:

(user_id, request_id)

The project creation service checks whether that user already has a
project with the supplied request ID:
- If found, it returns the existing project's response.
- If not found, it creates the project and stores the request ID.
The backend should perform this logic transactionally. A database unique
constraint is the final protection against duplicate rows if concurrent
requests race.
Why this is necessary
Consider this sequence:
1. Android sends a create request.
2. The backend creates and commits the project.
3. The response is lost because the connection drops.
4. Android cannot know whether the server created the project.
5. Android retries later.
Without idempotency, the retry could create a duplicate. With the same
request ID, the backend recognizes the retry and returns the original
project.

The request ID is not a restriction on how many projects a user can
create. It only identifies retries of the same create operation.
8. Authentication and token refresh
A background worker may run after the access token expires.
AuthRepository.refreshSession()
The refresh method reads the stored refresh token and calls the refresh
endpoint.

It returns a RefreshResult:
- Success: new access and refresh tokens were saved.
- InvalidToken: the refresh token is missing or the backend rejects
  it, for example with HTTP 401.
- Retry: a temporary failure occurred, such as a network problem or
  server error.
A temporary refresh failure should not clear otherwise valid stored
tokens. Tokens should be cleared when the refresh token is known to be
invalid, not merely because the network is unavailable.
Worker refresh flow
When project creation returns HTTP 401:
1. The worker calls authRepository.refreshSession().
2. If refresh succeeds, the worker retries the same project once using
   the same request ID and body.
3. If the refresh token is invalid, the project is marked NEEDS_AUTH.
4. If refresh cannot complete temporarily, the project is returned to
   PENDING and WorkManager retries later.
AuthViewModel.login()
After login succeeds:
1. AuthRepository.login() saves the new tokens.
2. AuthViewModel updates the login state to success.
3. It calls ProjectRepository.resumeProjectsAfterLogin().
4. The repository resets auth-blocked projects and schedules the
   worker.
This reconnects authentication with the pending offline queue.
9. Showing pending projects in the UI
ProjectViewModel
The Projects ViewModel combines:
- Projects fetched from the backend when online.
- Locally pending projects observed from Room.
A local pending record is mapped to a ProjectListItemResponse with:
- A temporary negative ID.
- isPendingSync = true.
- Its current syncStatus.
- The local title, category, and status.
The Projects screen can therefore show a newly created offline project
immediately without pretending it already exists on the server.

GET requests remain network-first. When offline, the app displays
pending local creations; it does not provide a cached offline copy of
all server projects.
ProjectCard
The card uses isPendingSync and syncStatus to display the
appropriate state:

###Sync status    Suggested UI text

  PENDING      Waiting to sync
  SYNCING      Syncing
  FAILED       Sync failed, with Retry action
  NEEDS_AUTH   Login required to sync

Pending projects should not navigate to the server-backed project
details screen using their temporary local IDs. They can be opened
normally after the server creates them and the local record is removed.