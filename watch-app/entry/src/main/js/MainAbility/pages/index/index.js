import router from '@system.router';

// Splash page. Wear Engine connection setup is deferred to the remote page
// because starting it on the very first page at launch freezes lite wearables.
export default {
    data: {},
    onShow() {
        setTimeout(function () {
            router.replace({ uri: 'pages/remote/remote' });
        }, 400);
    }
};
