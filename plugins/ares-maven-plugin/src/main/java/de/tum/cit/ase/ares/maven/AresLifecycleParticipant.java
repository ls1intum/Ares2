package de.tum.cit.ase.ares.maven;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import javax.inject.Inject;

import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.apache.maven.MavenExecutionException;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.apache.maven.rtinfo.RuntimeInformation;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;

/**
 * Sets up Ares for every project that declares this plugin, after Maven has
 * read the projects and before it plans the build. Maven runs it because the
 * plugin is declared with extensions set to true.
 */
public class AresLifecycleParticipant extends AbstractMavenLifecycleParticipant {

	/** The marker on a project this plugin has already set up. */
	private static final String WIRED = AresLifecycleParticipant.class.getName() + ".wired";

	/**
	 * Finds the Ares agent and the AspectJ runtime in the Maven repositories. Maven
	 * sets it by name, as {@code META-INF/plexus/components.xml} says.
	 */
	@Inject
	private RepositorySystem repositorySystem;

	/**
	 * Tells which Maven runs the build. Maven sets it by name, as
	 * {@code META-INF/plexus/components.xml} says.
	 */
	@Inject
	private RuntimeInformation runtimeInformation;

	/**
	 * Sets up every project that declares this plugin, or stops the build with the
	 * reason it cannot.
	 *
	 * @param session the build
	 * @throws MavenExecutionException if a project cannot be set up safely
	 */
	@Override
	public void afterProjectsRead(MavenSession session) throws MavenExecutionException {
		for (MavenProject project : session.getProjects()) {
			if (ProjectWiring.declaresPlugin(project) && project.getContextValue(WIRED) == null) {
				project.setContextValue(WIRED, Boolean.TRUE);
				try {
					MavenVersionCheck.check(runtimeInformation.getMavenVersion());
					wire(session, project, AresVersions.bundled());
				} catch (AresRefusal refusal) {
					throw new MavenExecutionException(refusal.getMessage(), refusal);
				}
			}
		}
	}

	/**
	 * Sets up one project: with Ares off, only the dependency, the JUnit settings
	 * and the readiness line; with Ares on, everything.
	 *
	 * @param session  the build
	 * @param project  the project
	 * @param versions the versions this plugin sets up
	 * @throws AresRefusal if the project cannot be set up safely
	 */
	private void wire(MavenSession session, MavenProject project, AresVersions versions) throws AresRefusal {
		AresSettings settings = AresSettings.read(project.getProperties(), ProjectWiring.folders(project));
		ProjectWiring.refuseConflicts(project, versions.ares());
		if (!settings.enabled()) {
			ProjectWiring.addDependencies(project, versions, false);
			ProjectWiring.configureSurefire(project, ProjectWiring.parameters(project, settings), null);
			ProjectWiring.bindGoals(project, false);
			return;
		}
		ProjectWiring.refuseSharedTestOutput(project);
		ProjectWiring.refuseUnreadOutput(project);
		ProjectWiring.refuseForkCountZero(project, session.getUserProperties(), session.getSystemProperties());
		ProjectWiring.refuseAresLeftOffTheClassPath(project, session.getUserProperties(),
				session.getSystemProperties());
		ProjectWiring.addDependencies(project, versions, settings.weaverEnabled());
		if (settings.weaverEnabled()) {
			ProjectWiring.addWeaver(project, versions);
		}
		ProjectWiring.addTestMarker(project, versions);
		Path agent = resolve(session, project, ProjectWiring.ARES_GROUP, ProjectWiring.ARES_ARTIFACT, "agent",
				versions.ares());
		Path runtime = resolve(session, project, ProjectWiring.ASPECTJ_GROUP, "aspectjrt", "", versions.aspectj());
		List<String> arguments = AresArgLine.aresArguments(agent, runtime, settings.agentEnabled());
		ProjectWiring.configureSurefire(project, ProjectWiring.parameters(project, settings), arguments);
		ProjectWiring.bindGoals(project, true);
	}

	/**
	 * Finds one JAR in the Maven repositories, downloading it if needed.
	 *
	 * @param session    the build
	 * @param project    the project, whose repositories are searched
	 * @param group      the artefact's group
	 * @param artifact   the artefact's name
	 * @param classifier its classifier, or empty
	 * @param version    its version
	 * @return the JAR on disk
	 * @throws AresRefusal if it cannot be found
	 */
	private Path resolve(MavenSession session, MavenProject project, String group, String artifact, String classifier,
			String version) throws AresRefusal {
		DefaultArtifact wanted = new DefaultArtifact(group, artifact, classifier, "jar", version);
		try {
			File file = repositorySystem
					.resolveArtifact(session.getRepositorySession(),
							new ArtifactRequest(wanted, project.getRemoteProjectRepositories(), null))
					.getArtifact().getFile();
			return file.toPath();
		} catch (ArtifactResolutionException missing) {
			throw new AresRefusal(AresMessages.localized("ares.maven.artifact.missing", wanted, missing.getMessage()),
					missing);
		}
	}
}
