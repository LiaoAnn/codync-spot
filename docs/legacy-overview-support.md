# Overview compatibility boundary (#90)

Production MainActivity.render → SpotPresentation.bind → SpotScreenView.bind →
HostFilterSession/projectOverview → OverviewGridPage + HostHealthSummary → SpotApp's private
OverviewAdapter → OverviewPageView.bind(grid, health). All public SpotScreenView constructors
share that dispatcher. PairingActivity returns to MainActivity. The debug source tree only
adds resource strings; there is no debug manifest or alternative overview entry. The app
module does not publish a library. This assessment was made against main 9324270.

## Removed / retained / unknown

| Surface | Decision and reason |
| --- | --- |
| SpotApp private legacy bind forwarding | Remove: no production dispatcher invokes it; inherited default fails explicitly. |
| Mixed cell's temporary OverviewPage | Remove: the private helper only consumes HostSnapshot, not pagination. |
| ShellOverviewPage legacy bind signature | Retain for explicit historical adapters; default throws. Existing overrides remain valid. |
| OverviewPageView.bind(OverviewPage) and legacy callbacks/layout | Retain for direct isolated callers and reuse/health/accessibility tests; not a production route. |
| SpotState.overviewPages/pageIndexOf and OverviewPage | Retain: historical per-host ordering and explicit fixtures. Indices are not Mixed projection indices. |
| Out-of-repository source consumers | Unknown; public repository alone cannot prove absence. No public signatures deleted and no binary compatibility guarantee asserted. |

A production shell adapter must implement Mixed binding. Neither overload falls back to the
other. Production legacy dispatch fails before mutating a view. The default Mixed overload
continues to throw even if an adapter implements legacy binding. Legacy direct view support
is limited to its existing isolated contract; it is not an alternative supported app layout.
Future deletion requires separately migrating all remaining direct tests and assessing source
consumers. Do not reconstruct a second product layout to maintain this seam.

## Existing coverage preserved

No fixtures or existing assertions change in this cleanup. In OverviewScreenshotTest,
myComputerPageOne/Two remain mine host local pages 0/1; workComputer remains work local page 0.
Its existing projectionForCase validates the complete key→full-name map, count and page count
and captures companion pages when production priority moves a bot. No global legacy index is
used to select a Mixed page. No/1/2/3/many, offline/connecting/pairing/update, long names, 1.3
and ±4 burn-in cases retain their state, complete strings and offsets. Direct legacy view
unit tests, typography, circle bounds and notice reuse tests remain intact.

Runtime LegacyOverviewBoundaryTest checks real SpotPresentation assembly, every projected
page's bot keys, explicit rejection of legacy dispatch without text mutation, and default
Mixed throw without invoking a legacy override. Full check/round runs retain #86 page stability,
#79 fixed-header and #92 name/selector centring tests. Screenshot filenames and SHA256 are
compared against a pre-change round run, including genuine app composition screenshots.
#91 transition collisions are outside this cleanup; equality does not claim they are fixed.
