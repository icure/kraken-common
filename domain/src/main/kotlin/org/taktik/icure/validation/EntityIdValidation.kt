package org.taktik.icure.validation

/**
 * Validation of entity ids performed at creation time.
 *
 * Entity ids are routinely used as path parameters in the REST controllers (e.g. `/rest/v2/patient/{patientId}`).
 * Characters that have a special meaning in a URL path would either break the routing or be silently truncated by
 * Spring/Tomcat (for instance everything after a `;` is interpreted as a matrix variable and dropped), so we reject
 * them as soon as an entity is created to avoid storing entities that could never be retrieved by their id.
 *
 * How strict the validation is depends on the [Mode], which is configurable per entity class (see
 * [org.taktik.icure.config.EntityIdValidationConfiguration]).
 */
object EntityIdValidation {
	enum class Mode {
		/**
		 * Any id is accepted.
		 */
		NONE,

		/**
		 * The id must not contain whitespaces, ISO control characters or any of the [FORBIDDEN_CHARACTERS].
		 */
		NO_FORBIDDEN_CHARACTERS,

		/**
		 * The id must be a UUID in its canonical lowercase form (`xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`, with `x` a
		 * lowercase hexadecimal digit), of any version.
		 *
		 * Must not be used for entities whose id is built from other fields, such as the `type|code|version` ids of
		 * Code and Tarification.
		 */
		STRICT_UUID,
	}

	/**
	 * Characters that are explicitly forbidden in an entity id by [Mode.NO_FORBIDDEN_CHARACTERS], because they are
	 * problematic when the id is used as a path parameter:
	 * - `/` and `\`: path separators;
	 * - `?` and `#`: start of the query string and of the fragment;
	 * - `%`: start of a percent-encoded sequence (e.g. `%2F` decodes to `/`);
	 * - `;`: separator of matrix variables, everything after it is stripped from the path segment by Spring.
	 *
	 * Note that `|`, used by composite ids such as `type|code|version` (e.g. Code, Tarification), is intentionally
	 * allowed.
	 */
	private val FORBIDDEN_CHARACTERS = setOf('/', '\\', '?', '#', '%', ';')

	private val LOWERCASE_CANONICAL_UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

	/**
	 * Checks that [id] is valid for a new entity according to [mode].
	 *
	 * @param id the id of the entity being created.
	 * @param mode how strictly [id] must be validated.
	 * @throws IllegalArgumentException if [id] is not valid according to [mode].
	 */
	fun checkValidForCreation(id: String, mode: Mode) {
		when (mode) {
			Mode.NONE -> {}
			Mode.NO_FORBIDDEN_CHARACTERS -> {
				val invalidChar = id.firstOrNull { it in FORBIDDEN_CHARACTERS || it.isWhitespace() || it.isISOControl() }
				require(invalidChar == null) {
					"Invalid entity id `$id`: an id cannot contain whitespaces, control characters or any of the following characters: ${FORBIDDEN_CHARACTERS.joinToString(" ")}"
				}
			}
			Mode.STRICT_UUID -> require(LOWERCASE_CANONICAL_UUID.matches(id)) {
				"Invalid entity id `$id`: an id must be a UUID in lowercase canonical form (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx)"
			}
		}
	}
}
