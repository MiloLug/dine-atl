#ifndef MEDIA_IOS_SETUP_H
#define MEDIA_IOS_SETUP_H

/* Every entry point calls it; the first call makes the session queue and activates the ambient
 * session (an inactive session's outputVolume and IO buffer go stale). */
void media_ios_set_up(void);

#endif
